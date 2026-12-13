package com.queryprofiler.core.profiler;

import com.queryprofiler.core.model.ExecutionPlan;
import com.queryprofiler.core.safety.SafetyGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.Properties;

/**
 * Profiles PostgreSQL SELECT queries using EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)
 * inside a read-only transaction with statement_timeout enforced.
 */
public class PostgresProfiler {

    private static final Logger log = LoggerFactory.getLogger(PostgresProfiler.class);

    public ExecutionPlan profile(String jdbcUri, String user, String password, String sql, int timeoutSeconds) {
        SafetyGuard.validateSqlReadOnly(sql);
        String masked = SafetyGuard.maskUri(jdbcUri);
        log.info("Profiling PostgreSQL query against {}", masked);

        Properties props = new Properties();
        if (user != null && !user.isBlank()) {
            props.setProperty("user", user);
        }
        if (password != null) {
            props.setProperty("password", password);
        }

        try (Connection conn = DriverManager.getConnection(jdbcUri, props)) {
            conn.setReadOnly(true);
            conn.setAutoCommit(false);

            try (Statement setup = conn.createStatement()) {
                setup.execute("SET TRANSACTION READ ONLY");
                setup.execute("SET LOCAL statement_timeout = '" + (timeoutSeconds * 1000L) + "ms'");
            }

            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(timeoutSeconds);
                String explainSql = "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql;
                try (ResultSet rs = stmt.executeQuery(explainSql)) {
                    if (rs.next()) {
                        String planJson = rs.getString(1);
                        return PlanParser.parsePostgresPlan(planJson);
                    }
                    throw new IllegalStateException("PostgreSQL EXPLAIN returned no rows.");
                }
            } finally {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("PostgreSQL profiling failed (" + masked + "): " + e.getMessage(), e);
        }
    }

    /**
     * Explicitly applies a CREATE INDEX statement. Must only be called when user opts in (--apply-index).
     */
    public void applyIndex(String jdbcUri, String user, String password, String createIndexDdl, int timeoutSeconds) {
        if (createIndexDdl == null || !createIndexDdl.trim().toUpperCase().startsWith("CREATE INDEX")) {
            throw new IllegalArgumentException("Only CREATE INDEX DDL is permitted during explicit index application.");
        }
        String masked = SafetyGuard.maskUri(jdbcUri);
        log.info("Applying explicit index on PostgreSQL ({}): {}", masked, createIndexDdl);

        Properties props = new Properties();
        if (user != null && !user.isBlank()) {
            props.setProperty("user", user);
        }
        if (password != null) {
            props.setProperty("password", password);
        }

        // CREATE INDEX CONCURRENTLY cannot run inside a transaction block; strip CONCURRENTLY if needed or run autocommit=true
        try (Connection conn = DriverManager.getConnection(jdbcUri, props)) {
            conn.setAutoCommit(true);
            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(Math.max(timeoutSeconds, 60));
                stmt.execute(createIndexDdl);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to apply PostgreSQL index (" + masked + "): " + e.getMessage(), e);
        }
    }
}
