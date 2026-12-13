package com.queryprofiler.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.queryprofiler.core.model.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class CliSupport {

    static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    private CliSupport() {
    }

    static String resolveQueryInput(String input) throws IOException {
        if (input != null && input.startsWith("@") && input.length() > 1) {
            return Files.readString(Path.of(input.substring(1)));
        }
        return input;
    }

    static String readFileIfPresent(String path) throws IOException {
        if (path == null || path.isBlank()) {
            return null;
        }
        return Files.readString(Path.of(path));
    }

    static void printParameterizedText(ParameterizedQuery pq) {
        System.out.println("=== Parameterized Query (" + pq.engine() + ") ===");
        System.out.println("Template Hash   : " + pq.templateHash());
        System.out.println("Positional SQL  : " + pq.positionalTemplate());
        System.out.println("Named Template  : " + pq.namedTemplate());
        System.out.println("Tables/Colls    : " + pq.tablesOrCollections());
        System.out.println("Equality Cols   : " + pq.equalityColumns());
        System.out.println("Range Cols      : " + pq.rangeColumns());
        System.out.println("Sort Cols       : " + pq.sortColumns());
        if (!pq.bindings().isEmpty()) {
            System.out.println("Bindings:");
            for (ParameterBinding b : pq.bindings()) {
                System.out.printf("  [%d] :%s (%s) = %s%n", b.index(), b.name(), b.type(), b.originalValue());
            }
        }
        if (!pq.nonSargablePredicates().isEmpty()) {
            System.out.println("Non-Sargable    : " + pq.nonSargablePredicates());
        }
        if (!pq.leadingWildcards().isEmpty()) {
            System.out.println("Leading Wildcard: " + pq.leadingWildcards());
        }
    }

    static void printReportText(ProfileReport report) {
        System.out.println("=== Query Profiler Report (" + report.engine() + ") ===");
        System.out.println("Target          : " + report.maskedTarget());
        System.out.println("Read-Only       : " + report.readOnlyEnforced());
        System.out.println("Safety Check    : " + (report.safetyPassed() ? "PASS" : "BLOCKED") + " - " + report.safetyMessage());
        System.out.println("CI Gate         : " + (report.passedGate() ? "PASS" : "FAIL"));

        if (report.parameterizedQuery() != null) {
            System.out.println();
            printParameterizedText(report.parameterizedQuery());
        }

        if (report.executionPlan() != null) {
            ExecutionPlan p = report.executionPlan();
            System.out.println("\n=== Execution Plan ===");
            System.out.printf("Execution Time  : %.2f ms%n", p.executionTimeMs());
            System.out.printf("Rows Examined   : %d%n", p.rowsExamined());
            System.out.printf("Rows Returned   : %d%n", p.rowsReturned());
            System.out.printf("Examined/Return : %.2fx%n", p.examinedToReturnedRatio());
            System.out.println("Uses Full Scan  : " + p.usesFullScan());
            System.out.println("In-Memory Sort  : " + p.hasInMemorySort());
            for (ScanNode node : p.scanNodes()) {
                System.out.printf("  - %s (target=%s, index=%s, examined=%d, returned=%d, fullScan=%s)%n",
                        node.nodeType(), node.relationName(), node.indexName(),
                        node.rowsExamined(), node.rowsReturned(), node.fullScan());
            }
        }

        System.out.println("\n=== Anti-Patterns (" + report.antiPatterns().size() + ") ===");
        if (report.antiPatterns().isEmpty()) {
            System.out.println("  None detected.");
        } else {
            for (AntiPattern ap : report.antiPatterns()) {
                System.out.printf("  [%s] %s: %s%n      Evidence: %s%n      Fix: %s%n",
                        ap.severity(), ap.title(), ap.description(), ap.evidence(), ap.recommendation());
            }
        }

        System.out.println("\n=== Index Recommendations (" + report.recommendations().size() + ") ===");
        if (report.recommendations().isEmpty()) {
            System.out.println("  No index changes recommended.");
        } else {
            for (IndexRecommendation rec : report.recommendations()) {
                System.out.println("  DDL: " + rec.ddlStatement());
                System.out.println("  Why: " + rec.rationale());
            }
        }

        if (report.beforeAfterComparison() != null) {
            BeforeAfterComparison c = report.beforeAfterComparison();
            System.out.println("\n=== Before / After Verification ===");
            System.out.printf("  Before: %.2f ms (%s, examined=%d)%n", c.beforeTimeMs(), c.beforeScanType(), c.beforeExamined());
            System.out.printf("  After : %.2f ms (%s, examined=%d)%n", c.afterTimeMs(), c.afterScanType(), c.afterExamined());
            System.out.printf("  Speedup: %.2fx%n", c.speedupFactor());
        }
    }
}
