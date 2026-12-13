package com.queryprofiler.core.safety;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.Select;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces read-only safety guarantees before any EXPLAIN ANALYZE or database execution,
 * and masks credentials in connection URIs so secrets are never logged.
 */
public final class SafetyGuard {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final List<String> FORBIDDEN_SQL_PREFIXES = List.of(
            "DROP", "DELETE", "UPDATE", "INSERT", "ALTER", "TRUNCATE",
            "GRANT", "REVOKE", "CREATE", "MERGE", "CALL", "EXEC", "EXECUTE", "REPLACE"
    );

    private static final Pattern URI_USERINFO_PATTERN =
            Pattern.compile("([a-zA-Z0-9+.:-]+://[^/:@\\s]+:)([^@\\s]+)(@)");

    private static final Pattern QUERY_PARAM_PASSWORD_PATTERN =
            Pattern.compile("([?&](?:password|pwd|pass)=)([^&\\s]+)", Pattern.CASE_INSENSITIVE);

    private SafetyGuard() {
    }

    /**
     * Validates that a SQL string is a single read-only SELECT statement.
     * Rejects destructive statements BEFORE EXPLAIN ANALYZE can execute them.
     */
    public static Select validateSqlReadOnly(String rawSql) {
        if (rawSql == null || rawSql.isBlank()) {
            throw new SafetyException("SQL query must not be blank.");
        }

        String trimmed = stripTrailingSemicolon(rawSql.trim());
        if (trimmed.contains(";")) {
            // Quick check for stacked statements; JSqlParser also rejects or parses multiple.
            try {
                var statements = CCJSqlParserUtil.parseStatements(rawSql);
                if (statements.size() > 1) {
                    throw new SafetyException("Multi-statement SQL is rejected for safety.");
                }
            } catch (JSQLParserException e) {
                throw new SafetyException("Invalid or multi-statement SQL rejected: " + e.getMessage(), e);
            }
        }

        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (String forbidden : FORBIDDEN_SQL_PREFIXES) {
            if (upper.startsWith(forbidden + " ") || upper.equals(forbidden)) {
                throw new SafetyException(
                        "Destructive SQL statement '" + forbidden + "' is blocked before EXPLAIN ANALYZE.");
            }
        }

        try {
            Statement stmt = CCJSqlParserUtil.parse(trimmed);
            if (!(stmt instanceof Select select)) {
                throw new SafetyException(
                        "Only read-only SELECT statements are allowed; rejected: " + stmt.getClass().getSimpleName());
            }
            return select;
        } catch (JSQLParserException e) {
            throw new SafetyException("Unable to parse SQL safely: " + e.getMessage(), e);
        }
    }

    /**
     * Validates that a MongoDB aggregation pipeline JSON contains no destructive write stages ($out, $merge).
     */
    public static JsonNode validateMongoPipelineReadOnly(String pipelineJson) {
        if (pipelineJson == null || pipelineJson.isBlank()) {
            throw new SafetyException("MongoDB pipeline JSON must not be blank.");
        }
        try {
            JsonNode root = MAPPER.readTree(pipelineJson);
            if (!root.isArray()) {
                throw new SafetyException("MongoDB aggregation pipeline must be a JSON array of stage objects.");
            }
            for (JsonNode stage : root) {
                if (!stage.isObject()) {
                    throw new SafetyException("Each MongoDB pipeline stage must be a JSON object.");
                }
                if (stage.has("$out") || stage.has("$merge")) {
                    throw new SafetyException(
                            "Destructive MongoDB stage ($out / $merge) is blocked before explain().");
                }
            }
            return root;
        } catch (SafetyException e) {
            throw e;
        } catch (Exception e) {
            throw new SafetyException("Invalid MongoDB pipeline JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Masks passwords in JDBC and MongoDB connection URIs.
     */
    public static String maskUri(String uri) {
        if (uri == null || uri.isBlank()) {
            return "<none>";
        }
        String masked = URI_USERINFO_PATTERN.matcher(uri).replaceAll("$1****$3");
        Matcher queryMatcher = QUERY_PARAM_PASSWORD_PATTERN.matcher(masked);
        return queryMatcher.replaceAll("$1****");
    }

    private static String stripTrailingSemicolon(String sql) {
        String s = sql;
        while (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        return s;
    }
}
