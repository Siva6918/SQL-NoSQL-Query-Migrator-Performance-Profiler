package com.queryprofiler.core.model;

/**
 * Supported database engines for query parameterization, profiling, and index recommendation.
 */
public enum DatabaseEngine {
    POSTGRES,
    MYSQL,
    MONGODB;

    public static DatabaseEngine fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Database engine must not be blank");
        }
        return switch (value.trim().toUpperCase()) {
            case "POSTGRES", "POSTGRESQL", "PG" -> POSTGRES;
            case "MYSQL", "MARIADB" -> MYSQL;
            case "MONGODB", "MONGO" -> MONGODB;
            default -> throw new IllegalArgumentException("Unsupported database engine: " + value);
        };
    }

    public boolean isSql() {
        return this == POSTGRES || this == MYSQL;
    }
}
