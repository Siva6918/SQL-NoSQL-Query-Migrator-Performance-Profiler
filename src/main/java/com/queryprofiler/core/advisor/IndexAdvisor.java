package com.queryprofiler.core.advisor;

import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ExecutionPlan;
import com.queryprofiler.core.model.IndexRecommendation;
import com.queryprofiler.core.model.ParameterizedQuery;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates exact CREATE INDEX (SQL) or db.collection.createIndex(...) (MongoDB) DDL statements
 * following Equality-Sort-Range (ESR) column ordering. Never executes DDL automatically.
 */
public class IndexAdvisor {

    private static final Pattern LOWER_UPPER_PATTERN =
            Pattern.compile("(LOWER|UPPER)\\s*\\(\\s*([a-zA-Z0-9_.]+)\\s*\\)", Pattern.CASE_INSENSITIVE);

    public List<IndexRecommendation> recommend(
            ParameterizedQuery query,
            ExecutionPlan plan,
            String collectionOverride
    ) {
        if (query == null) {
            return List.of();
        }
        List<IndexRecommendation> recommendations = new ArrayList<>();
        DatabaseEngine engine = query.engine();

        // Order columns by ESR: Equality -> Sort -> Range (deduplicated, preserving order)
        LinkedHashSet<String> esrCols = new LinkedHashSet<>();
        esrCols.addAll(query.equalityColumns());
        esrCols.addAll(query.sortColumns());
        esrCols.addAll(query.rangeColumns());

        String target = resolveTarget(query, plan, collectionOverride);

        if (!esrCols.isEmpty() && shouldRecommendIndex(plan)) {
            List<String> cols = new ArrayList<>(esrCols);
            String idxName = sanitizeIndexName("idx_" + target + "_" + String.join("_", cols));
            String ddl = buildDdl(engine, target, idxName, cols);
            String rationale = buildRationale(query, cols);
            recommendations.add(new IndexRecommendation(engine, target, cols, ddl, rationale, false));
        }

        // Functional index recommendation for PostgreSQL LOWER(col)/UPPER(col)
        if (engine == DatabaseEngine.POSTGRES && !query.nonSargablePredicates().isEmpty()) {
            for (String pred : query.nonSargablePredicates()) {
                Matcher m = LOWER_UPPER_PATTERN.matcher(pred);
                if (m.find()) {
                    String fn = m.group(1).toUpperCase(Locale.ROOT);
                    String col = m.group(2);
                    String idxName = sanitizeIndexName("idx_" + target + "_" + fn.toLowerCase() + "_" + col);
                    String ddl = "CREATE INDEX " + idxName + " ON " + target + " (" + fn + "(" + col + "));";
                    recommendations.add(new IndexRecommendation(
                            DatabaseEngine.POSTGRES,
                            target,
                            List.of(fn + "(" + col + ")"),
                            ddl,
                            "Expression index allows PostgreSQL to satisfy " + fn + "(" + col + ") predicates without a Seq Scan.",
                            true
                    ));
                }
            }
        }

        return List.copyOf(recommendations);
    }

    private boolean shouldRecommendIndex(ExecutionPlan plan) {
        if (plan == null) {
            return true;
        }
        return plan.usesFullScan() || plan.hasInMemorySort() || plan.examinedToReturnedRatio() > 2.0;
    }

    private String resolveTarget(ParameterizedQuery query, ExecutionPlan plan, String collectionOverride) {
        if (collectionOverride != null && !collectionOverride.isBlank()) {
            return collectionOverride.trim();
        }
        if (plan != null) {
            for (var node : plan.scanNodes()) {
                if (node.relationName() != null && !node.relationName().isBlank()) {
                    String rel = node.relationName();
                    int dot = rel.indexOf('.');
                    return dot >= 0 ? rel.substring(dot + 1) : rel;
                }
            }
        }
        if (!query.tablesOrCollections().isEmpty()) {
            return query.tablesOrCollections().get(0);
        }
        return query.engine() == DatabaseEngine.MONGODB ? "collection" : "target_table";
    }

    private String buildDdl(DatabaseEngine engine, String target, String idxName, List<String> cols) {
        if (engine == DatabaseEngine.MONGODB) {
            StringBuilder keys = new StringBuilder("{ ");
            for (int i = 0; i < cols.size(); i++) {
                if (i > 0) {
                    keys.append(", ");
                }
                keys.append("\"").append(cols.get(i)).append("\": 1");
            }
            keys.append(" }");
            return "db." + target + ".createIndex(" + keys + ", { name: \"" + idxName + "\" });";
        }
        return "CREATE INDEX " + idxName + " ON " + target + " (" + String.join(", ", cols) + ");";
    }

    private String buildRationale(ParameterizedQuery query, List<String> cols) {
        List<String> parts = new ArrayList<>();
        if (!query.equalityColumns().isEmpty()) {
            parts.add("equality=" + query.equalityColumns());
        }
        if (!query.sortColumns().isEmpty()) {
            parts.add("sort=" + query.sortColumns());
        }
        if (!query.rangeColumns().isEmpty()) {
            parts.add("range=" + query.rangeColumns());
        }
        return "ESR-ordered index (" + String.join(", ", cols) + ") derived from " + String.join("; ", parts) + ".";
    }

    public static String sanitizeIndexName(String raw) {
        String clean = raw.replaceAll("[^a-zA-Z0-9_]", "_").toLowerCase(Locale.ROOT);
        return clean.length() > 60 ? clean.substring(0, 60) : clean;
    }
}
