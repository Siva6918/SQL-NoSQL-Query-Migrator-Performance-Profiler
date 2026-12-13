package com.queryprofiler.core.parser;

import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterizedQuery;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SqlParameterizerTest {

    private final SqlParameterizer parameterizer = new SqlParameterizer();

    @Test
    void parameterizesLiteralsAndProducesDeterministicHash() {
        String q1 = "SELECT id, total_amount FROM orders WHERE customer_id = 42 AND status = 'PAID' AND total_amount > 99.50 ORDER BY created_at DESC LIMIT 20";
        String q2 = "  SELECT   id,  total_amount FROM orders   WHERE customer_id = 999 AND status = 'PENDING' AND total_amount > 12.00 ORDER BY created_at DESC LIMIT 50  ";

        ParameterizedQuery p1 = parameterizer.parameterize(DatabaseEngine.POSTGRES, q1);
        ParameterizedQuery p2 = parameterizer.parameterize(DatabaseEngine.POSTGRES, q2);

        assertEquals(p1.positionalTemplate(), p2.positionalTemplate());
        assertEquals(p1.templateHash(), p2.templateHash());
        assertFalse(p1.positionalTemplate().contains("42"));
        assertFalse(p1.positionalTemplate().contains("PAID"));
        assertTrue(p1.positionalTemplate().contains("?"));
        assertTrue(p1.namedTemplate().contains(":p1"));
        assertEquals(4, p1.bindings().size());
        assertEquals(java.util.List.of("orders"), p1.tablesOrCollections());
        assertTrue(p1.equalityColumns().contains("customer_id"));
        assertTrue(p1.equalityColumns().contains("status"));
        assertTrue(p1.rangeColumns().contains("total_amount"));
        assertTrue(p1.sortColumns().contains("created_at"));
    }

    @Test
    void detectsNonSargablePredicatesAndLeadingWildcards() {
        String sql = "SELECT id FROM users WHERE LOWER(email) = 'alice@example.com' AND YEAR(created_at) = 2025 AND score + 10 > 50 AND name LIKE '%smith'";
        ParameterizedQuery pq = parameterizer.parameterize(DatabaseEngine.MYSQL, sql);

        assertEquals(3, pq.nonSargablePredicates().size());
        assertEquals(1, pq.leadingWildcards().size());
    }
}
