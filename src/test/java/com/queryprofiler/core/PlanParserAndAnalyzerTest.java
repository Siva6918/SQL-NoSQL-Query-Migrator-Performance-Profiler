package com.queryprofiler.core;

import com.queryprofiler.core.model.AntiPattern;
import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ProfileReport;
import com.queryprofiler.web.SampleCatalog;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlanParserAndAnalyzerTest {

    private final QueryProfilerService service = new QueryProfilerService();

    @Test
    void detectsPostgresSeqScanAndRecommendsCompositeIndex() {
        var sample = SampleCatalog.samples().stream()
                .filter(s -> s.id().equals("pg-seq-scan"))
                .findFirst().orElseThrow();

        ProfileReport report = service.analyze(ProfileRequest.builder(DatabaseEngine.POSTGRES, sample.query())
                .planFixtureJson(sample.planJson())
                .build());

        assertTrue(report.safetyPassed());
        assertFalse(report.passedGate());
        assertTrue(report.executionPlan().usesFullScan());
        assertTrue(report.executionPlan().hasInMemorySort());
        assertTrue(report.antiPatterns().stream().anyMatch(a -> a.type() == AntiPattern.Type.FULL_TABLE_SCAN));
        assertTrue(report.antiPatterns().stream().anyMatch(a -> a.type() == AntiPattern.Type.HIGH_EXAMINED_RATIO));
        assertTrue(report.antiPatterns().stream().anyMatch(a -> a.type() == AntiPattern.Type.MISSING_COMPOSITE_INDEX));
        assertFalse(report.recommendations().isEmpty());
        String ddl = report.recommendations().get(0).ddlStatement();
        assertTrue(ddl.startsWith("CREATE INDEX "));
        assertTrue(ddl.contains("ON orders (customer_id, status, created_at, total_amount)"));
    }

    @Test
    void passesGateForIndexedPostgresPlan() {
        var sample = SampleCatalog.samples().stream()
                .filter(s -> s.id().equals("pg-indexed-pass"))
                .findFirst().orElseThrow();

        ProfileReport report = service.analyze(ProfileRequest.builder(DatabaseEngine.POSTGRES, sample.query())
                .planFixtureJson(sample.planJson())
                .build());

        assertTrue(report.safetyPassed());
        assertTrue(report.passedGate());
        assertFalse(report.executionPlan().usesFullScan());
        assertTrue(report.antiPatterns().isEmpty());
    }

    @Test
    void detectsMysqlFullScanAndFilesort() {
        var sample = SampleCatalog.samples().stream()
                .filter(s -> s.id().equals("mysql-full-scan"))
                .findFirst().orElseThrow();

        ProfileReport report = service.analyze(ProfileRequest.builder(DatabaseEngine.MYSQL, sample.query())
                .planFixtureJson(sample.planJson())
                .build());

        assertFalse(report.passedGate());
        assertTrue(report.executionPlan().usesFullScan());
        assertTrue(report.executionPlan().hasInMemorySort());
        assertTrue(report.antiPatterns().stream().anyMatch(a -> a.type() == AntiPattern.Type.NON_SARGABLE_PREDICATE));
        assertFalse(report.recommendations().isEmpty());
    }

    @Test
    void detectsMongoCollscanAndRecommendsCreateIndex() {
        var sample = SampleCatalog.samples().stream()
                .filter(s -> s.id().equals("mongo-collscan"))
                .findFirst().orElseThrow();

        ProfileReport report = service.analyze(ProfileRequest.builder(DatabaseEngine.MONGODB, sample.query())
                .planFixtureJson(sample.planJson())
                .collection("transactions")
                .build());

        assertFalse(report.passedGate());
        assertTrue(report.executionPlan().usesFullScan());
        assertTrue(report.executionPlan().hasInMemorySort());
        assertFalse(report.recommendations().isEmpty());
        assertTrue(report.recommendations().get(0).ddlStatement()
                .contains("db.transactions.createIndex("));
    }
}
