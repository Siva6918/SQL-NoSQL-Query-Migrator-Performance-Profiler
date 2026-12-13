package com.queryprofiler.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
        name = "query-profiler",
        mixinStandardHelpOptions = true,
        version = "query-profiler 1.0.0",
        description = "SQL/NoSQL Query Migrator and Performance Profiler CLI",
        subcommands = {
                ParameterizeCommand.class,
                ProfileCommand.class,
                CheckCommand.class,
                ServerCommand.class
        }
)
public class QueryProfilerCli implements Runnable {

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    public static void main(String[] args) {
        int exitCode = new CommandLine(new QueryProfilerCli()).execute(args);
        System.exit(exitCode);
    }
}
