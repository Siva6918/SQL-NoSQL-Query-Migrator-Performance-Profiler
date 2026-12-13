package com.queryprofiler.core.model;

import java.util.List;

/**
 * Result of parsing and parameterizing an ad-hoc SQL query or MongoDB aggregation pipeline.
 */
public record ParameterizedQuery(
        DatabaseEngine engine,
        String originalQuery,
        String positionalTemplate,
        String namedTemplate,
        String templateHash,
        List<ParameterBinding> bindings,
        List<String> tablesOrCollections,
        List<String> equalityColumns,
        List<String> rangeColumns,
        List<String> sortColumns,
        List<String> nonSargablePredicates,
        List<String> leadingWildcards
) {
}
