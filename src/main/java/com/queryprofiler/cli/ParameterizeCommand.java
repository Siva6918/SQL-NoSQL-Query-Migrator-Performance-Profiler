package com.queryprofiler.cli;

import com.queryprofiler.core.QueryProfilerService;
import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterizedQuery;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable;

@Command(
        name = "parameterize",
        description = "Parse and parameterize a SQL query or MongoDB aggregation pipeline into a reusable template."
)
public class ParameterizeCommand implements Callable<Integer> {

    @Option(names = {"-e", "--engine"}, required = true, description = "Database engine: postgres, mysql, mongodb")
    private String engine;

    @Option(names = {"-q", "--query"}, required = true, description = "SQL query or MongoDB pipeline JSON (prefix with @ for file)")
    private String query;

    @Option(names = {"-f", "--format"}, defaultValue = "text", description = "Output format: text or json")
    private String format;

    @Override
    public Integer call() throws Exception {
        QueryProfilerService service = new QueryProfilerService();
        DatabaseEngine dbEngine = DatabaseEngine.fromString(engine);
        String resolvedQuery = CliSupport.resolveQueryInput(query);
        ParameterizedQuery pq = service.parameterize(dbEngine, resolvedQuery);

        if ("json".equalsIgnoreCase(format)) {
            System.out.println(CliSupport.JSON.writeValueAsString(pq));
        } else {
            CliSupport.printParameterizedText(pq);
        }
        return 0;
    }
}
