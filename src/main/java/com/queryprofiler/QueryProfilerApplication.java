package com.queryprofiler;

import com.queryprofiler.cli.QueryProfilerCli;
import com.queryprofiler.core.QueryProfilerService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import picocli.CommandLine;

import java.util.Set;

@SpringBootApplication
public class QueryProfilerApplication {

    private static final Set<String> CLI_COMMANDS = Set.of(
            "parameterize", "profile", "check", "--help", "-h", "--version", "-V"
    );

    public static void main(String[] args) {
        if (args.length > 0 && CLI_COMMANDS.contains(args[0])) {
            int exitCode = new CommandLine(new QueryProfilerCli()).execute(args);
            System.exit(exitCode);
            return;
        }
        SpringApplication.run(QueryProfilerApplication.class, args);
    }

    @Bean
    public QueryProfilerService queryProfilerService() {
        return new QueryProfilerService();
    }
}
