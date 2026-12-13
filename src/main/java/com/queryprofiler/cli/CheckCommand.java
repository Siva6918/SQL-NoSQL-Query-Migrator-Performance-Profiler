package com.queryprofiler.cli;

import com.queryprofiler.core.ProfileRequest;
import com.queryprofiler.core.QueryProfilerService;
import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ProfileReport;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable;

@Command(
        name = "check",
        description = "CI gate: exits non-zero (2) if a full scan, high-severity anti-pattern, or slow query above threshold is detected."
)
public class CheckCommand implements Callable<Integer> {

    @Option(names = {"-e", "--engine"}, required = true, description = "Database engine: postgres, mysql, mongodb")
    private String engine;

    @Option(names = {"-q", "--query"}, required = true, description = "SQL query or MongoDB pipeline JSON (prefix with @ for file)")
    private String query;

    @Option(names = {"--uri"}, description = "JDBC or MongoDB connection URI")
    private String uri;

    @Option(names = {"--user"}, description = "Database username (JDBC)")
    private String user;

    @Option(names = {"--password"}, description = "Database password (JDBC)")
    private String password;

    @Option(names = {"--database"}, description = "MongoDB database name")
    private String database;

    @Option(names = {"--collection"}, description = "MongoDB collection name")
    private String collection;

    @Option(names = {"--plan-file"}, description = "Path to saved EXPLAIN JSON fixture")
    private String planFile;

    @Option(names = {"--timeout"}, defaultValue = "10", description = "Query timeout in seconds (default: 10)")
    private int timeout;

    @Option(names = {"--max-ratio"}, defaultValue = "10.0", description = "Max examined-to-returned ratio (default: 10.0)")
    private double maxRatio;

    @Option(names = {"--max-time-ms"}, defaultValue = "100.0", description = "Max execution time threshold in ms (default: 100.0)")
    private double maxTimeMs;

    @Option(names = {"-f", "--format"}, defaultValue = "text", description = "Output format: text or json")
    private String format;

    @Override
    public Integer call() throws Exception {
        QueryProfilerService service = new QueryProfilerService();
        DatabaseEngine dbEngine = DatabaseEngine.fromString(engine);
        String resolvedQuery = CliSupport.resolveQueryInput(query);
        String planJson = CliSupport.readFileIfPresent(planFile);

        ProfileRequest request = ProfileRequest.builder(dbEngine, resolvedQuery)
                .uri(uri)
                .user(user)
                .password(password)
                .database(database)
                .collection(collection)
                .planFixtureJson(planJson)
                .timeoutSeconds(timeout)
                .maxExaminedRatio(maxRatio)
                .maxTimeMs(maxTimeMs)
                .build();

        ProfileReport report = service.analyze(request);
        if ("json".equalsIgnoreCase(format)) {
            System.out.println(CliSupport.JSON.writeValueAsString(report));
        } else {
            CliSupport.printReportText(report);
        }

        if (!report.safetyPassed() || !report.passedGate()) {
            System.err.println("CI GATE FAILED: full scan, high-severity anti-pattern, or execution time > "
                    + maxTimeMs + " ms detected.");
            return 2;
        }
        return 0;
    }
}
