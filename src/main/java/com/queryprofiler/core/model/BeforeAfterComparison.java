package com.queryprofiler.core.model;

/**
 * Measured before/after execution comparison when an index is explicitly applied.
 */
public record BeforeAfterComparison(
        double beforeTimeMs,
        double afterTimeMs,
        double speedupFactor,
        long beforeExamined,
        long afterExamined,
        String beforeScanType,
        String afterScanType,
        String appliedDdl
) {
}
