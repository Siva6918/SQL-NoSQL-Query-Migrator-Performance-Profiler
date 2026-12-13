package com.queryprofiler.core.analyzer;

import com.queryprofiler.core.model.AntiPattern;
import com.queryprofiler.core.model.ExecutionPlan;
import com.queryprofiler.core.model.ParameterizedQuery;
import com.queryprofiler.core.model.ScanNode;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Detects SQL and MongoDB performance anti-patterns from both AST/pipeline structure
 * and live or fixture execution plans.
 */
public class AntiPatternDetector {

    public static final double DEFAULT_MAX_EXAMINED_RATIO = 10.0;
    private static final long MIN_EXAMINED_FOR_RATIO_ALERT = 100L;

    public List<AntiPattern> detect(ParameterizedQuery query, ExecutionPlan plan) {
        return detect(query, plan, DEFAULT_MAX_EXAMINED_RATIO);
    }

    public List<AntiPattern> detect(ParameterizedQuery query, ExecutionPlan plan, double maxExaminedRatio) {
        List<AntiPattern> findings = new ArrayList<>();

        if (plan != null) {
            if (plan.usesFullScan()) {
                String scanEvidence = plan.scanNodes().stream()
                        .filter(ScanNode::fullScan)
                        .map(n -> n.nodeType() + (n.relationName() != null ? " on " + n.relationName() : "")
                                + " (examined " + n.rowsExamined() + " rows)")
                        .collect(Collectors.joining("; "));
                findings.add(new AntiPattern(
                        AntiPattern.Type.FULL_TABLE_SCAN,
                        AntiPattern.Severity.HIGH,
                        "Full Table / Collection Scan Detected",
                        "The query engine scanned all rows/documents instead of using an index.",
                        scanEvidence.isBlank() ? "Full scan node present in execution plan" : scanEvidence,
                        "Add a selective B-Tree or compound index covering the WHERE / $match predicates."
                ));
            }

            if (plan.rowsExamined() >= MIN_EXAMINED_FOR_RATIO_ALERT
                    && plan.examinedToReturnedRatio() > maxExaminedRatio) {
                findings.add(new AntiPattern(
                        AntiPattern.Type.HIGH_EXAMINED_RATIO,
                        AntiPattern.Severity.HIGH,
                        "High Examined-to-Returned Ratio (" + plan.examinedToReturnedRatio() + "x)",
                        "The engine examined far more rows/documents than it returned, wasting CPU and I/O.",
                        "Examined=" + plan.rowsExamined() + ", Returned=" + plan.rowsReturned()
                                + " (threshold=" + maxExaminedRatio + "x)",
                        "Narrow the scan with a composite index on equality and range predicates."
                ));
            }

            if (plan.hasInMemorySort()) {
                findings.add(new AntiPattern(
                        AntiPattern.Type.IN_MEMORY_SORT,
                        AntiPattern.Severity.MEDIUM,
                        "In-Memory / Filesort Operation",
                        "Results are sorted in memory or on disk instead of reading in index order.",
                        "Execution plan contains a Sort / Filesort / SORT stage.",
                        "Include ORDER BY / $sort columns in the trailing position of a composite index."
                ));
            }
        }

        if (query != null) {
            for (String expr : query.nonSargablePredicates()) {
                findings.add(new AntiPattern(
                        AntiPattern.Type.NON_SARGABLE_PREDICATE,
                        AntiPattern.Severity.HIGH,
                        "Non-Sargable Predicate Prevents Index Usage",
                        "Wrapping a column in a function, arithmetic expression, or $expr prevents standard B-Tree index seeks.",
                        expr,
                        "Rewrite predicate to compare the raw column (e.g., range bounds instead of YEAR(col)) or create a functional index."
                ));
            }

            for (String wildcard : query.leadingWildcards()) {
                findings.add(new AntiPattern(
                        AntiPattern.Type.LEADING_WILDCARD_LIKE,
                        AntiPattern.Severity.MEDIUM,
                        "Leading Wildcard Pattern Match",
                        "A leading '%'/'_' LIKE pattern or unanchored $regex cannot use a standard prefix B-Tree index.",
                        wildcard,
                        "Use a prefix match ('foo%'), anchored regex ('^foo'), trigram/GIN index (PostgreSQL pg_trgm), or full-text search."
                ));
            }

            boolean hasEq = !query.equalityColumns().isEmpty();
            boolean hasRangeOrSort = !query.rangeColumns().isEmpty() || !query.sortColumns().isEmpty();
            boolean planShowsInefficiency = plan == null
                    || plan.usesFullScan()
                    || plan.hasInMemorySort()
                    || (plan.rowsExamined() >= MIN_EXAMINED_FOR_RATIO_ALERT
                    && plan.examinedToReturnedRatio() > maxExaminedRatio);

            if (hasEq && hasRangeOrSort && planShowsInefficiency) {
                findings.add(new AntiPattern(
                        AntiPattern.Type.MISSING_COMPOSITE_INDEX,
                        AntiPattern.Severity.HIGH,
                        "Missing Composite Index (Equality + Range/Sort)",
                        "Query combines equality filters with range filters or sorting without an optimal composite index.",
                        "Equality=" + query.equalityColumns()
                                + ", Range=" + query.rangeColumns()
                                + ", Sort=" + query.sortColumns(),
                        "Create a composite index ordered by Equality -> Sort -> Range (ESR rule)."
                ));
            }
        }

        return List.copyOf(findings);
    }
}
