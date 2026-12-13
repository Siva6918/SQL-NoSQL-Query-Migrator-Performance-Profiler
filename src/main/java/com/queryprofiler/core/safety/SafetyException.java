package com.queryprofiler.core.safety;

/**
 * Thrown when a query or operation violates read-only or safety guardrails.
 */
public class SafetyException extends RuntimeException {
    public SafetyException(String message) {
        super(message);
    }

    public SafetyException(String message, Throwable cause) {
        super(message, cause);
    }
}
