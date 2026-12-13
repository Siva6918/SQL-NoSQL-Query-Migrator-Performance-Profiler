package com.queryprofiler.core.model;

/**
 * Represents a single scan or sort node extracted from a database execution plan.
 */
public record ScanNode(
        String nodeType,
        String relationName,
        String indexName,
        String filter,
        long rowsExamined,
        long rowsReturned,
        double cost,
        boolean fullScan,
        double executionTimeMs
) {
}
