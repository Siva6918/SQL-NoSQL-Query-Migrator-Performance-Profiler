package com.queryprofiler.core.profiler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ExecutionPlan;
import com.queryprofiler.core.model.ScanNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalizes raw PostgreSQL, MySQL, and MongoDB EXPLAIN JSON outputs into ExecutionPlan.
 */
public final class PlanParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern MYSQL_ANALYZE_TIME_PATTERN =
            Pattern.compile("actual time=[0-9.]+\\.\\.([0-9.]+)\\s+rows=([0-9]+)\\s+loops=([0-9]+)");

    private PlanParser() {
    }

    public static ExecutionPlan parse(DatabaseEngine engine, String rawPlanJson) {
        return switch (engine) {
            case POSTGRES -> parsePostgresPlan(rawPlanJson);
            case MYSQL -> parseMysqlPlan(rawPlanJson, null);
            case MONGODB -> parseMongoPlan(rawPlanJson);
        };
    }

    public static ExecutionPlan parsePostgresPlan(String rawPlanJson) {
        try {
            JsonNode root = MAPPER.readTree(rawPlanJson);
            JsonNode top = root.isArray() && !root.isEmpty() ? root.get(0) : root;
            double executionTimeMs = top.path("Execution Time").asDouble(0.0);
            double planningTimeMs = top.path("Planning Time").asDouble(0.0);
            JsonNode planNode = top.path("Plan");

            List<ScanNode> nodes = new ArrayList<>();
            long[] totals = {0L, 0L}; // [examined, returned]
            boolean[] flags = {false, false}; // [usesFullScan, hasInMemorySort]

            if (!planNode.isMissingNode()) {
                totals[1] = Math.max(0L, planNode.path("Actual Rows").asLong(0L));
                walkPostgresNode(planNode, nodes, totals, flags);
            }

            long examined = Math.max(totals[0], totals[1]);
            long returned = totals[1];
            double ratio = computeRatio(examined, returned);

            return new ExecutionPlan(
                    DatabaseEngine.POSTGRES,
                    rawPlanJson,
                    executionTimeMs,
                    planningTimeMs,
                    examined,
                    returned,
                    ratio,
                    flags[0],
                    flags[1],
                    List.copyOf(nodes)
            );
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse PostgreSQL EXPLAIN JSON: " + e.getMessage(), e);
        }
    }

    private static void walkPostgresNode(
            JsonNode node,
            List<ScanNode> nodes,
            long[] totals,
            boolean[] flags
    ) {
        String nodeType = node.path("Node Type").asText("Unknown");
        String relation = node.path("Relation Name").asText(null);
        String indexName = node.path("Index Name").asText(null);
        String filter = node.path("Filter").asText(null);
        long actualRows = node.path("Actual Rows").asLong(0L);
        long loops = Math.max(1L, node.path("Actual Loops").asLong(1L));
        long removedByFilter = node.path("Rows Removed by Filter").asLong(0L);
        long nodeExamined = (actualRows + removedByFilter) * loops;
        double cost = node.path("Total Cost").asDouble(0.0);
        double actualTime = node.path("Actual Total Time").asDouble(0.0);

        boolean isFullScan = "Seq Scan".equalsIgnoreCase(nodeType);
        if (isFullScan) {
            flags[0] = true;
        }
        if ("Sort".equalsIgnoreCase(nodeType)) {
            flags[1] = true;
        }

        if (relation != null || isFullScan || "Sort".equalsIgnoreCase(nodeType) || indexName != null) {
            nodes.add(new ScanNode(
                    nodeType,
                    relation,
                    indexName,
                    filter,
                    nodeExamined,
                    actualRows * loops,
                    cost,
                    isFullScan,
                    actualTime
            ));
        }

        if (relation != null) {
            totals[0] += nodeExamined;
        }

        JsonNode children = node.path("Plans");
        if (children.isArray()) {
            for (JsonNode child : children) {
                walkPostgresNode(child, nodes, totals, flags);
            }
        }
    }

    public static ExecutionPlan parseMysqlPlan(String rawPlanJson, String explainAnalyzeText) {
        try {
            JsonNode root = MAPPER.readTree(rawPlanJson);
            JsonNode queryBlock = root.path("query_block");

            List<ScanNode> nodes = new ArrayList<>();
            long[] totals = {0L, 0L}; // [examined, returned]
            boolean[] flags = {false, false}; // [usesFullScan, hasInMemorySort]

            double queryCost = queryBlock.path("cost_info").path("query_cost").asDouble(0.0);
            walkMysqlNode(queryBlock, nodes, totals, flags);

            double execTimeMs = 0.0;
            if (explainAnalyzeText != null && !explainAnalyzeText.isBlank()) {
                Matcher m = MYSQL_ANALYZE_TIME_PATTERN.matcher(explainAnalyzeText);
                if (m.find()) {
                    execTimeMs = Double.parseDouble(m.group(1));
                    long actualRows = Long.parseLong(m.group(2));
                    long loops = Long.parseLong(m.group(3));
                    totals[1] = actualRows * loops;
                }
            }

            long examined = Math.max(totals[0], totals[1]);
            long returned = Math.max(0L, totals[1]);
            double ratio = computeRatio(examined, returned);

            return new ExecutionPlan(
                    DatabaseEngine.MYSQL,
                    rawPlanJson,
                    execTimeMs > 0 ? execTimeMs : queryCost,
                    0.0,
                    examined,
                    returned,
                    ratio,
                    flags[0],
                    flags[1],
                    List.copyOf(nodes)
            );
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse MySQL EXPLAIN JSON: " + e.getMessage(), e);
        }
    }

    private static void walkMysqlNode(
            JsonNode node,
            List<ScanNode> nodes,
            long[] totals,
            boolean[] flags
    ) {
        if (node == null || node.isMissingNode()) {
            return;
        }
        if (node.isObject()) {
            if (node.has("using_filesort") && node.get("using_filesort").asBoolean(false)) {
                flags[1] = true;
                nodes.add(new ScanNode("Filesort", null, null, null, 0, 0, 0, false, 0));
            }
            if (node.has("table")) {
                JsonNode table = node.get("table");
                String tableName = table.path("table_name").asText("unknown");
                String accessType = table.path("access_type").asText("UNKNOWN");
                String key = table.path("key").asText(null);
                String attachedCondition = table.path("attached_condition").asText(null);
                long rowsExamined = table.path("rows_examined_per_scan").asLong(0L);
                long rowsProduced = table.path("rows_produced_per_join").asLong(rowsExamined);
                double cost = table.path("cost_info").path("read_cost").asDouble(0.0);
                boolean isFullScan = "ALL".equalsIgnoreCase(accessType);
                if (isFullScan) {
                    flags[0] = true;
                }
                totals[0] += rowsExamined;
                if (totals[1] == 0) {
                    totals[1] = rowsProduced;
                }
                nodes.add(new ScanNode(
                        "MySQL:" + accessType,
                        tableName,
                        key,
                        attachedCondition,
                        rowsExamined,
                        rowsProduced,
                        cost,
                        isFullScan,
                        0.0
                ));
            }
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                if (!"table".equals(entry.getKey())) {
                    walkMysqlNode(entry.getValue(), nodes, totals, flags);
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                walkMysqlNode(child, nodes, totals, flags);
            }
        }
    }

    public static ExecutionPlan parseMongoPlan(String rawPlanJson) {
        try {
            JsonNode root = MAPPER.readTree(rawPlanJson);
            JsonNode stats = root.path("executionStats");
            if (stats.isMissingNode() && root.has("stages") && root.get("stages").isArray()) {
                for (JsonNode stage : root.get("stages")) {
                    if (stage.has("$cursor") && stage.get("$cursor").has("executionStats")) {
                        stats = stage.get("$cursor").get("executionStats");
                        break;
                    }
                }
            }

            double execTimeMs = stats.path("executionTimeMillis").asDouble(0.0);
            long docsExamined = stats.path("totalDocsExamined").asLong(0L);
            long nReturned = stats.path("nReturned").asLong(0L);

            List<ScanNode> nodes = new ArrayList<>();
            boolean[] flags = {false, false}; // [usesFullScan, hasInMemorySort]

            JsonNode stages = stats.path("executionStages");
            if (!stages.isMissingNode()) {
                walkMongoStage(stages, nodes, flags);
            }

            double ratio = computeRatio(docsExamined, nReturned);

            return new ExecutionPlan(
                    DatabaseEngine.MONGODB,
                    rawPlanJson,
                    execTimeMs,
                    0.0,
                    docsExamined,
                    nReturned,
                    ratio,
                    flags[0],
                    flags[1],
                    List.copyOf(nodes)
            );
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to parse MongoDB explain JSON: " + e.getMessage(), e);
        }
    }

    private static void walkMongoStage(JsonNode stage, List<ScanNode> nodes, boolean[] flags) {
        if (stage == null || stage.isMissingNode() || !stage.isObject()) {
            return;
        }
        String stageName = stage.path("stage").asText("UNKNOWN");
        String indexName = stage.path("indexName").asText(null);
        String filter = stage.has("filter") ? stage.get("filter").toString() : null;
        long docsExamined = stage.path("docsExamined").asLong(stage.path("keysExamined").asLong(0L));
        long nReturned = stage.path("nReturned").asLong(0L);
        double execMs = stage.path("executionTimeMillisEstimate").asDouble(0.0);

        boolean isFullScan = "COLLSCAN".equalsIgnoreCase(stageName);
        if (isFullScan) {
            flags[0] = true;
        }
        if ("SORT".equalsIgnoreCase(stageName) || "SORT_KEY_GENERATOR".equalsIgnoreCase(stageName)) {
            flags[1] = true;
        }

        nodes.add(new ScanNode(
                stageName,
                stage.path("ns").asText(null),
                indexName,
                filter,
                docsExamined,
                nReturned,
                0.0,
                isFullScan,
                execMs
        ));

        if (stage.has("inputStage")) {
            walkMongoStage(stage.get("inputStage"), nodes, flags);
        }
        if (stage.has("inputStages") && stage.get("inputStages").isArray()) {
            for (JsonNode child : stage.get("inputStages")) {
                walkMongoStage(child, nodes, flags);
            }
        }
        if (stage.has("shards") && stage.get("shards").isArray()) {
            for (JsonNode shard : stage.get("shards")) {
                walkMongoStage(shard.path("executionStages"), nodes, flags);
            }
        }
    }

    private static double computeRatio(long examined, long returned) {
        if (examined <= 0) {
            return 0.0;
        }
        long denom = Math.max(1L, returned);
        return Math.round(((double) examined / denom) * 100.0) / 100.0;
    }
}
