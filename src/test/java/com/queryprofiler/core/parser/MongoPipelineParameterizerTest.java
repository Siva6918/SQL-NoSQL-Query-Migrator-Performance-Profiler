package com.queryprofiler.core.parser;

import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterizedQuery;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MongoPipelineParameterizerTest {

    private final MongoPipelineParameterizer parameterizer = new MongoPipelineParameterizer();

    @Test
    void parameterizesStagesAndPreservesFieldRefs() {
        String p1 = """
                [
                  { "$match": { "tenantId": "acme", "status": "ACTIVE", "amount": { "$gte": 250 } } },
                  { "$group": { "_id": "$customerId", "total": { "$sum": "$amount" } } },
                  { "$sort": { "total": -1 } },
                  { "$limit": 10 }
                ]
                """;
        String p2 = """
                [
                  { "$match": { "status": "PENDING", "tenantId": "globex", "amount": { "$gte": 900 } } },
                  { "$group": { "_id": "$customerId", "total": { "$sum": "$amount" } } },
                  { "$sort": { "total": -1 } },
                  { "$limit": 25 }
                ]
                """;

        ParameterizedQuery r1 = parameterizer.parameterize(p1);
        ParameterizedQuery r2 = parameterizer.parameterize(p2);

        assertEquals(DatabaseEngine.MONGODB, r1.engine());
        assertEquals(r1.templateHash(), r2.templateHash());
        assertTrue(r1.positionalTemplate().contains("\"$amount\""));
        assertFalse(r1.positionalTemplate().contains("acme"));
        assertTrue(r1.equalityColumns().contains("tenantId"));
        assertTrue(r1.rangeColumns().contains("amount"));
        assertTrue(r1.sortColumns().contains("total"));
        assertEquals(4, r1.bindings().size());
    }

    @Test
    void detectsUnanchoredRegexAndExpr() {
        String pipeline = """
                [
                  { "$match": { "email": { "$regex": "gmail.com" }, "$expr": { "$gt": ["$a", "$b"] } } }
                ]
                """;
        ParameterizedQuery pq = parameterizer.parameterize(pipeline);
        assertEquals(1, pq.leadingWildcards().size());
        assertEquals(1, pq.nonSargablePredicates().size());
    }
}
