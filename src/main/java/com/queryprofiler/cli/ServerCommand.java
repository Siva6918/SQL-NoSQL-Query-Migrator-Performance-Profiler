package com.queryprofiler.cli;

import com.queryprofiler.QueryProfilerApplication;
import org.springframework.boot.SpringApplication;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable;

@Command(
        name = "server",
        description = "Launch the Spring Boot Web UI and REST API server."
)
public class ServerCommand implements Callable<Integer> {

    @Option(names = {"-p", "--port"}, defaultValue = "8080", description = "HTTP server port (default: 8080)")
    private int port;

    @Override
    public Integer call() {
        SpringApplication.run(QueryProfilerApplication.class, "--server.port=" + port);
        return 0;
    }
}
