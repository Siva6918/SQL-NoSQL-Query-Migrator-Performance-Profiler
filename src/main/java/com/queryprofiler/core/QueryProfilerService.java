package com.queryprofiler.core;

import com.queryprofiler.core.advisor.IndexAdvisor;
import com.queryprofiler.core.analyzer.AntiPatternDetector;
import com.queryprofiler.core.model.*;
import com.queryprofiler.core.parser.MongoPipelineParameterizer;
import com.queryprofiler.core.parser.SqlParameterizer;
import com.queryprofiler.core.profiler.MongoProfiler;
import com.queryprofiler.core.profiler.MysqlProfiler;
import com.queryprofiler.core.profiler.PlanParser;
import com.queryprofiler.core.profiler.PostgresProfiler;
import com.queryprofiler.core.safety.SafetyException;
import com.queryprofiler.core.safety.SafetyGuard;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Core orchestrator shared by both the picocli CLI and the Spring Boot Web API/UI.
 */
public class QueryProfilerService {

    private final SqlParameterizer sqlParameterizer = new SqlParameterizer();
    private final MongoPipelineParameterizer mongoParameterizer = new MongoPipelineParameterizer();
    private final AntiPatternDetector antiPatternDetector = new AntiPatternDetector();
    private final IndexAdvisor indexAdvisor = new IndexAdvisor();
    private final PostgresProfiler postgresProfiler = new PostgresProfiler();
    private final MysqlProfiler mysqlProfiler = new MysqlProfiler();
    private final MongoProfiler mongoProfiler = new MongoProfiler();

    public ParameterizedQuery parameterize(DatabaseEngine engine, String query) {
        if (engine == DatabaseEngine.MONGODB) {
            return mongoParameterizer.parameterize(query);
        }
        return sqlParameterizer.parameterize(engine, query);
    }

    public ProfileReport analyze(ProfileRequest request) {
        if (request == null || request.engine() == null) {
            throw new IllegalArgumentException("ProfileRequest and engine are required.");
        }

        String maskedUri = SafetyGuard.maskUri(request.uri());

        ParameterizedQuery parameterized;
        try {
            parameterized = parameterize(request.engine(), request.query());
        } catch (SafetyException e) {
            return new ProfileReport(
                    request.engine(),
                    maskedUri,
                    true,
                    false,
                    e.getMessage(),
                    null,
                    null,
                    List.of(),
                    List.of(),
                    null,
                    false
            );
        }

        ExecutionPlan plan = resolvePlan(request);
        double maxRatio = request.maxExaminedRatio() > 0
                ? request.maxExaminedRatio()
                : AntiPatternDetector.DEFAULT_MAX_EXAMINED_RATIO;

        List<AntiPattern> antiPatterns = antiPatternDetector.detect(parameterized, plan, maxRatio);
        List<IndexRecommendation> recommendations = indexAdvisor.recommend(parameterized, plan, request.collection());

        BeforeAfterComparison comparison = null;
        if (request.applyIndex() && request.confirmApply()
                && !recommendations.isEmpty()
                && hasLiveConnection(request)
                && plan != null) {
            comparison = applyAndReprofile(request, plan, recommendations.get(0));
        }

        boolean passedGate = evaluateGate(plan, antiPatterns, request.maxTimeMs());

        return new ProfileReport(
                request.engine(),
                maskedUri,
                true,
                true,
                "Read-only safety check passed.",
                parameterized,
                plan,
                antiPatterns,
                recommendations,
                comparison,
                passedGate
        );
    }

    private ExecutionPlan resolvePlan(ProfileRequest request) {
        if (request.planFixtureJson() != null && !request.planFixtureJson().isBlank()) {
            return PlanParser.parse(request.engine(), request.planFixtureJson());
        }
        if (!hasLiveConnection(request)) {
            return null;
        }
        int timeout = request.timeoutSeconds() > 0 ? request.timeoutSeconds() : 10;
        return switch (request.engine()) {
            case POSTGRES -> postgresProfiler.profile(
                    request.uri(), request.user(), request.password(), request.query(), timeout);
            case MYSQL -> mysqlProfiler.profile(
                    request.uri(), request.user(), request.password(), request.query(), timeout);
            case MONGODB -> mongoProfiler.profile(
                    request.uri(), request.database(), request.collection(), request.query(), timeout);
        };
    }

    private BeforeAfterComparison applyAndReprofile(
            ProfileRequest request,
            ExecutionPlan beforePlan,
            IndexRecommendation rec
    ) {
        int timeout = request.timeoutSeconds() > 0 ? request.timeoutSeconds() : 10;
        switch (request.engine()) {
            case POSTGRES -> postgresProfiler.applyIndex(
                    request.uri(), request.user(), request.password(), rec.ddlStatement(), timeout);
            case MYSQL -> mysqlProfiler.applyIndex(
                    request.uri(), request.user(), request.password(), rec.ddlStatement(), timeout);
            case MONGODB -> {
                Map<String, Object> keys = new LinkedHashMap<>();
                for (String col : rec.columns()) {
                    keys.put(col, 1);
                }
                mongoProfiler.applyIndex(
                        request.uri(), request.database(), rec.target(), keys,
                        IndexAdvisor.sanitizeIndexName("idx_" + rec.target() + "_" + String.join("_", rec.columns())));
            }
        }

        ExecutionPlan afterPlan = resolvePlan(request);
        double beforeMs = beforePlan.executionTimeMs();
        double afterMs = afterPlan != null ? afterPlan.executionTimeMs() : 0.0;
        double speedup = (afterMs > 0) ? Math.round((beforeMs / afterMs) * 100.0) / 100.0 : 0.0;

        String beforeScan = beforePlan.scanNodes().isEmpty() ? "N/A" : beforePlan.scanNodes().get(0).nodeType();
        String afterScan = (afterPlan == null || afterPlan.scanNodes().isEmpty())
                ? "N/A" : afterPlan.scanNodes().get(0).nodeType();

        return new BeforeAfterComparison(
                beforeMs,
                afterMs,
                speedup,
                beforePlan.rowsExamined(),
                afterPlan != null ? afterPlan.rowsExamined() : 0L,
                beforeScan,
                afterScan,
                rec.ddlStatement()
        );
    }

    private boolean hasLiveConnection(ProfileRequest request) {
        return request.uri() != null && !request.uri().isBlank();
    }

    private boolean evaluateGate(ExecutionPlan plan, List<AntiPattern> antiPatterns, double maxTimeMs) {
        if (plan != null) {
            if (plan.usesFullScan()) {
                return false;
            }
            if (maxTimeMs > 0 && plan.executionTimeMs() > maxTimeMs) {
                return false;
            }
        }
        return antiPatterns.stream().noneMatch(a -> a.severity() == AntiPattern.Severity.HIGH);
    }
}
