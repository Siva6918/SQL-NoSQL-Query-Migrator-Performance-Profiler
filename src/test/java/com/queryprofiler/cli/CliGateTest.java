package com.queryprofiler.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CliGateTest {

    @TempDir
    Path tempDir;

    @Test
    void checkCommandFailsOnFullScanAndPassesOnIndexedPlan() throws Exception {
        Path seqScanPlan = tempDir.resolve("seq_scan.json");
        Files.writeString(seqScanPlan, """
                [
                  {
                    "Plan": {
                      "Node Type": "Seq Scan",
                      "Relation Name": "orders",
                      "Actual Rows": 10,
                      "Rows Removed by Filter": 9990,
                      "Actual Loops": 1,
                      "Total Cost": 500.0,
                      "Actual Total Time": 120.5
                    },
                    "Execution Time": 121.0
                  }
                ]
                """);

        int failExit = new CommandLine(new QueryProfilerCli()).execute(
                "check",
                "--engine", "postgres",
                "--query", "SELECT id FROM orders WHERE customer_id = 42",
                "--plan-file", seqScanPlan.toString(),
                "--max-time-ms", "100"
        );
        assertEquals(2, failExit);

        Path indexScanPlan = tempDir.resolve("index_scan.json");
        Files.writeString(indexScanPlan, """
                [
                  {
                    "Plan": {
                      "Node Type": "Index Scan",
                      "Relation Name": "orders",
                      "Index Name": "idx_orders_customer_id",
                      "Actual Rows": 10,
                      "Rows Removed by Filter": 0,
                      "Actual Loops": 1,
                      "Total Cost": 8.0,
                      "Actual Total Time": 0.35
                    },
                    "Execution Time": 0.45
                  }
                ]
                """);

        int passExit = new CommandLine(new QueryProfilerCli()).execute(
                "check",
                "--engine", "postgres",
                "--query", "SELECT id FROM orders WHERE customer_id = 42",
                "--plan-file", indexScanPlan.toString(),
                "--max-time-ms", "100"
        );
        assertEquals(0, passExit);
    }

    @Test
    void parameterizeCommandExitsZero() {
        int exit = new CommandLine(new QueryProfilerCli()).execute(
                "parameterize",
                "--engine", "postgres",
                "--query", "SELECT id FROM orders WHERE customer_id = 42",
                "--format", "json"
        );
        assertEquals(0, exit);
    }
}
