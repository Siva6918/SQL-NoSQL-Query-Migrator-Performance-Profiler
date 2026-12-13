package com.queryprofiler.web;

import com.queryprofiler.core.ProfileRequest;
import com.queryprofiler.core.QueryProfilerService;
import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterizedQuery;
import com.queryprofiler.core.model.ProfileReport;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ProfilerController {

    private final QueryProfilerService profilerService;

    @Value("${profiler.demo-mode:true}")
    private boolean demoMode;

    public ProfilerController(QueryProfilerService profilerService) {
        this.profilerService = profilerService;
    }

    public record ParameterizeApiRequest(
            @NotBlank String engine,
            @NotBlank String query
    ) {
    }

    public record AnalyzeApiRequest(
            @NotBlank String engine,
            @NotBlank String query,
            String planJson,
            String uri,
            String user,
            String password,
            String database,
            String collection,
            Integer timeoutSeconds,
            Double maxExaminedRatio,
            Double maxTimeMs,
            Boolean applyIndex,
            Boolean confirmApply
    ) {
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "demoMode", demoMode,
                "supportedEngines", List.of("POSTGRES", "MYSQL", "MONGODB")
        );
    }

    @GetMapping("/samples")
    public List<SampleCatalog.SampleQuery> samples() {
        return SampleCatalog.samples();
    }

    @PostMapping("/parameterize")
    public ResponseEntity<?> parameterize(@Valid @RequestBody ParameterizeApiRequest req) {
        try {
            DatabaseEngine engine = DatabaseEngine.fromString(req.engine());
            ParameterizedQuery result = profilerService.parameterize(engine, req.query());
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/analyze")
    public ResponseEntity<?> analyze(@Valid @RequestBody AnalyzeApiRequest req) {
        try {
            DatabaseEngine engine = DatabaseEngine.fromString(req.engine());
            ProfileRequest profileReq = ProfileRequest.builder(engine, req.query())
                    .planFixtureJson(req.planJson())
                    .uri(req.uri())
                    .user(req.user())
                    .password(req.password())
                    .database(req.database())
                    .collection(req.collection())
                    .timeoutSeconds(req.timeoutSeconds() != null ? req.timeoutSeconds() : 10)
                    .maxExaminedRatio(req.maxExaminedRatio() != null ? req.maxExaminedRatio() : 10.0)
                    .maxTimeMs(req.maxTimeMs() != null ? req.maxTimeMs() : 100.0)
                    .applyIndex(Boolean.TRUE.equals(req.applyIndex()))
                    .confirmApply(Boolean.TRUE.equals(req.confirmApply()))
                    .build();

            ProfileReport report = profilerService.analyze(profileReq);
            return ResponseEntity.ok(report);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
