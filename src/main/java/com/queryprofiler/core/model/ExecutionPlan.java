package com.queryprofiler.core.model;

import java.util.List;

/**
 * Normalized execution plan metrics across PostgreSQL, MySQL, and MongoDB.
 */
public record ExecutionPlan(
        DatabaseEngine engine,
        String rawPlanJson,
        double executionTimeMs,
        double planningTimeMs,
        long rowsExamined,
        long rowsReturned,
        double examinedToReturnedRatio,
        boolean usesFullScan,
        boolean hasInMemorySort,
        List<ScanNode> scanNodes
) {
}
