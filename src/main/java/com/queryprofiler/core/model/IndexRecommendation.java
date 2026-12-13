package com.queryprofiler.core.model;

import java.util.List;

/**
 * Actionable index DDL recommendation for SQL or MongoDB.
 */
public record IndexRecommendation(
        DatabaseEngine engine,
        String target,
        List<String> columns,
        String ddlStatement,
        String rationale,
        boolean functionalIndex
) {
}
