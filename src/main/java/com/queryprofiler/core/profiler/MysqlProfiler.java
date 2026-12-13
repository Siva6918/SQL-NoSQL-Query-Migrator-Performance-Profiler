package com.queryprofiler.core.profiler;

import com.queryprofiler.core.model.ExecutionPlan;
import com.queryprofiler.core.safety.SafetyGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.Properties;

/**
 * Profiles MySQL SELECT queries using EXPLAIN FORMAT=JSON and EXPLAIN ANALYZE
 * inside a read-only session with query timeout enforced.
 */
public class MysqlProfiler {

    private static final Logger log = LoggerFactory.getLogger(MysqlProfiler.class);

    public ExecutionPlan profile(String jdbcUri, String user, String password, String sql, int timeoutSeconds) {
        SafetyGuard.validateSqlReadOnly(sql);
        String masked = SafetyGuard.maskUri(jdbcUri);
        log.info("Profiling MySQL query against {}", masked);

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
                setup.execute("SET SESSION TRANSACTION READ ONLY");
                setup.execute("SET SESSION max_execution_time = " + (timeoutSeconds * 1000L));
            } catch (SQLException ignored) {
                // Older MySQL / MariaDB variants may not support max_execution_time; setQueryTimeout still applies
            }

            String jsonPlan;
            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(timeoutSeconds);
                try (ResultSet rs = stmt.executeQuery("EXPLAIN FORMAT=JSON " + sql)) {
                    if (!rs.next()) {
                        throw new IllegalStateException("MySQL EXPLAIN FORMAT=JSON returned no rows.");
                    }
                    jsonPlan = rs.getString(1);
                }
            }

            String analyzeText = null;
            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(timeoutSeconds);
                try (ResultSet rs = stmt.executeQuery("EXPLAIN ANALYZE " + sql)) {
                    if (rs.next()) {
                        analyzeText = rs.getString(1);
                    }
                }
            } catch (SQLException e) {
                log.debug("EXPLAIN ANALYZE unavailable or skipped ({}): {}", masked, e.getMessage());
            } finally {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                }
            }

            return PlanParser.parseMysqlPlan(jsonPlan, analyzeText);
        } catch (SQLException e) {
            throw new IllegalStateException("MySQL profiling failed (" + masked + "): " + e.getMessage(), e);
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
        log.info("Applying explicit index on MySQL ({}): {}", masked, createIndexDdl);

        Properties props = new Properties();
        if (user != null && !user.isBlank()) {
            props.setProperty("user", user);
        }
        if (password != null) {
            props.setProperty("password", password);
        }

        try (Connection conn = DriverManager.getConnection(jdbcUri, props)) {
            conn.setAutoCommit(true);
            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(Math.max(timeoutSeconds, 60));
                stmt.execute(createIndexDdl);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to apply MySQL index (" + masked + "): " + e.getMessage(), e);
        }
    }
}
