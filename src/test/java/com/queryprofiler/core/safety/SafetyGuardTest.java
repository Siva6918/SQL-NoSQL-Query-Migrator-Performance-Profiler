package com.queryprofiler.core.safety;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SafetyGuardTest {

    @Test
    void rejectsDestructiveSqlBeforeExplainAnalyze() {
        String[] dangerous = {
                "DROP TABLE orders",
                "DELETE FROM orders WHERE id = 1",
                "UPDATE orders SET status = 'PAID'",
                "INSERT INTO orders (id) VALUES (1)",
                "ALTER TABLE orders ADD COLUMN x INT",
                "TRUNCATE TABLE orders",
                "GRANT ALL ON orders TO public",
                "REVOKE ALL ON orders FROM public",
                "SELECT * FROM orders; DROP TABLE orders"
        };

        for (String sql : dangerous) {
            assertThrows(SafetyException.class, () -> SafetyGuard.validateSqlReadOnly(sql),
                    "Expected SafetyException for: " + sql);
        }
    }

    @Test
    void allowsReadOnlySelect() {
        assertDoesNotThrow(() -> SafetyGuard.validateSqlReadOnly(
                "SELECT id, total_amount FROM orders WHERE customer_id = 42 ORDER BY created_at DESC LIMIT 10"));
    }

    @Test
    void rejectsDestructiveMongoStages() {
        assertThrows(SafetyException.class, () -> SafetyGuard.validateMongoPipelineReadOnly(
                "[{\"$match\": {\"status\": \"PAID\"}}, {\"$out\": \"archive_orders\"}]"));
        assertThrows(SafetyException.class, () -> SafetyGuard.validateMongoPipelineReadOnly(
                "[{\"$match\": {\"status\": \"PAID\"}}, {\"$merge\": {\"into\": \"summary\"}}]"));
    }

    @Test
    void masksCredentialsInUris() {
        String pg = SafetyGuard.maskUri("jdbc:postgresql://profiler:SuperSecret123@db.internal:5432/app");
        assertFalse(pg.contains("SuperSecret123"));
        assertTrue(pg.contains("profiler:****@db.internal:5432/app"));

        String mongo = SafetyGuard.maskUri("mongodb://admin:MyPass99@mongo.internal:27017/app?authSource=admin");
        assertFalse(mongo.contains("MyPass99"));
        assertTrue(mongo.contains("admin:****@mongo.internal:27017"));

        String queryParam = SafetyGuard.maskUri("jdbc:mysql://localhost:3306/app?user=root&password=secretValue&useSSL=false");
        assertFalse(queryParam.contains("secretValue"));
        assertTrue(queryParam.contains("password=****"));
    }
}
