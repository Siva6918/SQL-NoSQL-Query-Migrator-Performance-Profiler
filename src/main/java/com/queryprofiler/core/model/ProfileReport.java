package com.queryprofiler.core.model;

import java.util.List;

/**
 * Complete profiling, anti-pattern, and index recommendation report.
 */
public record ProfileReport(
        DatabaseEngine engine,
        String maskedTarget,
        boolean readOnlyEnforced,
        boolean safetyPassed,
        String safetyMessage,
        ParameterizedQuery parameterizedQuery,
        ExecutionPlan executionPlan,
        List<AntiPattern> antiPatterns,
        List<IndexRecommendation> recommendations,
        BeforeAfterComparison beforeAfterComparison,
        boolean passedGate
) {
}
