package com.queryprofiler.core.model;

/**
 * Detected query or execution-plan anti-pattern.
 */
public record AntiPattern(
        Type type,
        Severity severity,
        String title,
        String description,
        String evidence,
        String recommendation
) {
    public enum Type {
        FULL_TABLE_SCAN,
        HIGH_EXAMINED_RATIO,
        NON_SARGABLE_PREDICATE,
        LEADING_WILDCARD_LIKE,
        MISSING_COMPOSITE_INDEX,
        IN_MEMORY_SORT
    }

    public enum Severity {
        HIGH,
        MEDIUM,
        LOW
    }
}
