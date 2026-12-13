package com.queryprofiler.core.parser;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterBinding;
import com.queryprofiler.core.model.ParameterizedQuery;
import com.queryprofiler.core.safety.SafetyGuard;

import java.util.*;

/**
 * Parses MongoDB aggregation pipelines (JSON arrays), extracts literal bindings,
 * produces canonical parameterized templates, computes deterministic hashes,
 * and identifies $match/$sort fields and unanchored $regex / $expr anti-patterns.
 */
public class MongoPipelineParameterizer {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private static final Set<String> RANGE_OPERATORS = Set.of("$gt", "$gte", "$lt", "$lte", "$ne");

    public ParameterizedQuery parameterize(String pipelineJson) {
        JsonNode root = SafetyGuard.validateMongoPipelineReadOnly(pipelineJson);

        List<ParameterBinding> bindings = new ArrayList<>();
        Set<String> collections = new LinkedHashSet<>();
        Set<String> equalityFields = new LinkedHashSet<>();
        Set<String> rangeFields = new LinkedHashSet<>();
        Set<String> sortFields = new LinkedHashSet<>();
        Set<String> nonSargable = new LinkedHashSet<>();
        Set<String> leadingWildcards = new LinkedHashSet<>();

        int[] counter = {0};
        JsonNode positionalAst = transformPipeline(
                root, false, counter, bindings, collections,
                equalityFields, rangeFields, sortFields, nonSargable, leadingWildcards);

        int[] namedCounter = {0};
        JsonNode namedAst = transformPipeline(
                root, true, namedCounter, new ArrayList<>(), new LinkedHashSet<>(),
                new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>(),
                new LinkedHashSet<>(), new LinkedHashSet<>());

        try {
            Object canonicalPositional = MAPPER.treeToValue(positionalAst, Object.class);
            Object canonicalNamed = MAPPER.treeToValue(namedAst, Object.class);
            String positional = MAPPER.writeValueAsString(canonicalPositional);
            String named = MAPPER.writeValueAsString(canonicalNamed);
            String hash = HashUtil.sha256Hex(positional);

            return new ParameterizedQuery(
                    DatabaseEngine.MONGODB,
                    pipelineJson.trim(),
                    positional,
                    named,
                    hash,
                    List.copyOf(bindings),
                    List.copyOf(collections),
                    List.copyOf(equalityFields),
                    List.copyOf(rangeFields),
                    List.copyOf(sortFields),
                    List.copyOf(nonSargable),
                    List.copyOf(leadingWildcards)
            );
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize parameterized MongoDB pipeline", e);
        }
    }

    private JsonNode transformPipeline(
            JsonNode root,
            boolean namedMode,
            int[] counter,
            List<ParameterBinding> bindings,
            Set<String> collections,
            Set<String> equalityFields,
            Set<String> rangeFields,
            Set<String> sortFields,
            Set<String> nonSargable,
            Set<String> leadingWildcards
    ) {
        ArrayNode outStages = MAPPER.createArrayNode();
        for (JsonNode stage : root) {
            ObjectNode outStage = MAPPER.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = stage.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String stageName = entry.getKey();
                JsonNode stageBody = entry.getValue();

                if ("$match".equals(stageName) && stageBody.isObject()) {
                    outStage.set(stageName, transformMatch(
                            stageBody, namedMode, counter, bindings,
                            equalityFields, rangeFields, nonSargable, leadingWildcards));
                } else if ("$sort".equals(stageName) && stageBody.isObject()) {
                    stageBody.fieldNames().forEachRemaining(sortFields::add);
                    outStage.set(stageName, stageBody.deepCopy());
                } else if ("$lookup".equals(stageName) && stageBody.isObject()) {
                    if (stageBody.has("from")) {
                        collections.add(stageBody.get("from").asText());
                    }
                    outStage.set(stageName, stageBody.deepCopy());
                } else if ("$limit".equals(stageName) || "$skip".equals(stageName)) {
                    outStage.set(stageName, replaceLiteral(stageBody, namedMode, counter, bindings));
                } else {
                    outStage.set(stageName, transformGeneric(stageBody, namedMode, counter, bindings));
                }
            }
            outStages.add(outStage);
        }
        return outStages;
    }

    private JsonNode transformMatch(
            JsonNode node,
            boolean namedMode,
            int[] counter,
            List<ParameterBinding> bindings,
            Set<String> equalityFields,
            Set<String> rangeFields,
            Set<String> nonSargable,
            Set<String> leadingWildcards
    ) {
        if (!node.isObject()) {
            return replaceLiteral(node, namedMode, counter, bindings);
        }
        ObjectNode out = MAPPER.createObjectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String key = entry.getKey();
            JsonNode val = entry.getValue();

            if ("$expr".equals(key)) {
                nonSargable.add("$expr in $match: " + val.toString());
                out.set(key, transformGeneric(val, namedMode, counter, bindings));
            } else if ("$and".equals(key) || "$or".equals(key) || "$nor".equals(key)) {
                ArrayNode arr = MAPPER.createArrayNode();
                if (val.isArray()) {
                    for (JsonNode item : val) {
                        arr.add(transformMatch(item, namedMode, counter, bindings,
                                equalityFields, rangeFields, nonSargable, leadingWildcards));
                    }
                }
                out.set(key, arr);
            } else if (!key.startsWith("$")) {
                if (val.isObject()) {
                    ObjectNode opObj = MAPPER.createObjectNode();
                    Iterator<Map.Entry<String, JsonNode>> ops = val.fields();
                    while (ops.hasNext()) {
                        Map.Entry<String, JsonNode> op = ops.next();
                        String opKey = op.getKey();
                        JsonNode opVal = op.getValue();
                        if ("$eq".equals(opKey) || "$in".equals(opKey)) {
                            equalityFields.add(key);
                        } else if (RANGE_OPERATORS.contains(opKey)) {
                            rangeFields.add(key);
                        } else if ("$regex".equals(opKey) && opVal.isTextual()) {
                            String pattern = opVal.asText();
                            if (!pattern.startsWith("^")) {
                                leadingWildcards.add(key + " $regex '" + pattern + "'");
                            }
                        }
                        if ("$options".equals(opKey)) {
                            opObj.set(opKey, opVal.deepCopy());
                        } else {
                            opObj.set(opKey, transformGeneric(opVal, namedMode, counter, bindings));
                        }
                    }
                    out.set(key, opObj);
                } else {
                    equalityFields.add(key);
                    out.set(key, replaceLiteral(val, namedMode, counter, bindings));
                }
            } else {
                out.set(key, transformGeneric(val, namedMode, counter, bindings));
            }
        }
        return out;
    }

    private JsonNode transformGeneric(
            JsonNode node,
            boolean namedMode,
            int[] counter,
            List<ParameterBinding> bindings
    ) {
        if (node.isObject()) {
            ObjectNode out = MAPPER.createObjectNode();
            node.fields().forEachRemaining(e ->
                    out.set(e.getKey(), transformGeneric(e.getValue(), namedMode, counter, bindings)));
            return out;
        }
        if (node.isArray()) {
            ArrayNode arr = MAPPER.createArrayNode();
            for (JsonNode item : node) {
                arr.add(transformGeneric(item, namedMode, counter, bindings));
            }
            return arr;
        }
        return replaceLiteral(node, namedMode, counter, bindings);
    }

    private JsonNode replaceLiteral(
            JsonNode node,
            boolean namedMode,
            int[] counter,
            List<ParameterBinding> bindings
    ) {
        if (node.isTextual()) {
            String text = node.asText();
            // Preserve MongoDB field path references like "$amount"
            if (text.startsWith("$")) {
                return node.deepCopy();
            }
            return emit(namedMode, counter, bindings, "STRING", text);
        }
        if (node.isIntegralNumber()) {
            return emit(namedMode, counter, bindings, "INTEGER", node.asText());
        }
        if (node.isFloatingPointNumber()) {
            return emit(namedMode, counter, bindings, "DECIMAL", node.asText());
        }
        if (node.isBoolean()) {
            return emit(namedMode, counter, bindings, "BOOLEAN", node.asText());
        }
        return node.deepCopy();
    }

    private TextNode emit(
            boolean namedMode,
            int[] counter,
            List<ParameterBinding> bindings,
            String type,
            String value
    ) {
        counter[0]++;
        String name = "p" + counter[0];
        bindings.add(new ParameterBinding(counter[0], name, type, value));
        return TextNode.valueOf(namedMode ? ":" + name : "?");
    }
}
