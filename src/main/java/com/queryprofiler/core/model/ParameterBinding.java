package com.queryprofiler.core.model;

/**
 * Represents a literal value extracted during query parameterization.
 */
public record ParameterBinding(
        int index,
        String name,
        String type,
        String originalValue
) {
}
