package com.queryprofiler.core.parser;

import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterBinding;
import com.queryprofiler.core.model.ParameterizedQuery;
import com.queryprofiler.core.safety.SafetyGuard;
import net.sf.jsqlparser.expression.*;
import net.sf.jsqlparser.expression.operators.arithmetic.Addition;
import net.sf.jsqlparser.expression.operators.arithmetic.Division;
import net.sf.jsqlparser.expression.operators.arithmetic.Multiplication;
import net.sf.jsqlparser.expression.operators.arithmetic.Subtraction;
import net.sf.jsqlparser.expression.operators.relational.*;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.select.OrderByElement;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import net.sf.jsqlparser.util.deparser.ExpressionDeParser;
import net.sf.jsqlparser.util.deparser.SelectDeParser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Parses SQL SELECT statements using JSqlParser, extracts literal bindings,
 * produces positional (?) and named (:pN) parameterized templates,
 * computes a deterministic template hash, and detects non-sargable predicates.
 */
public class SqlParameterizer {

    public ParameterizedQuery parameterize(DatabaseEngine engine, String rawSql) {
        if (engine == null || !engine.isSql()) {
            throw new IllegalArgumentException("SqlParameterizer requires POSTGRES or MYSQL engine.");
        }
        Select select = SafetyGuard.validateSqlReadOnly(rawSql);

        List<ParameterBinding> bindings = new ArrayList<>();
        String positional = normalizeWhitespace(deparse(select, false, bindings));

        // Second pass for named parameters (:p1, :p2, ...) without duplicating bindings
        String named = normalizeWhitespace(deparse(select, true, new ArrayList<>()));

        List<String> tables = new ArrayList<>(
                new TablesNamesFinder().getTableList((net.sf.jsqlparser.statement.Statement) select));
        Set<String> equalityCols = new LinkedHashSet<>();
        Set<String> rangeCols = new LinkedHashSet<>();
        Set<String> sortCols = new LinkedHashSet<>();
        Set<String> nonSargable = new LinkedHashSet<>();
        Set<String> leadingWildcards = new LinkedHashSet<>();

        analyzeSelectAst(select, equalityCols, rangeCols, sortCols, nonSargable, leadingWildcards);

        String hash = HashUtil.sha256Hex(positional);

        return new ParameterizedQuery(
                engine,
                rawSql.trim(),
                positional,
                named,
                hash,
                List.copyOf(bindings),
                List.copyOf(tables),
                List.copyOf(equalityCols),
                List.copyOf(rangeCols),
                List.copyOf(sortCols),
                List.copyOf(nonSargable),
                List.copyOf(leadingWildcards)
        );
    }

    private String deparse(Select select, boolean namedMode, List<ParameterBinding> bindings) {
        StringBuilder buffer = new StringBuilder();
        SelectDeParser selectDeParser = new SelectDeParser();
        ExpressionDeParser exprDeParser = new ParameterizingExpressionDeParser(
                selectDeParser, buffer, namedMode, bindings);
        selectDeParser.setExpressionVisitor(exprDeParser);
        selectDeParser.setBuffer(buffer);
        select.accept(selectDeParser);
        return buffer.toString();
    }

    private void analyzeSelectAst(
            Select select,
            Set<String> equalityCols,
            Set<String> rangeCols,
            Set<String> sortCols,
            Set<String> nonSargable,
            Set<String> leadingWildcards
    ) {
        if (!(select instanceof PlainSelect plainSelect)) {
            return;
        }
        if (plainSelect.getWhere() != null) {
            plainSelect.getWhere().accept(new ExpressionVisitorAdapter() {
                @Override
                public void visit(EqualsTo expr) {
                    inspectComparison(expr.getLeftExpression(), expr.getRightExpression(), true,
                            equalityCols, rangeCols, nonSargable);
                    super.visit(expr);
                }

                @Override
                public void visit(GreaterThan expr) {
                    inspectComparison(expr.getLeftExpression(), expr.getRightExpression(), false,
                            equalityCols, rangeCols, nonSargable);
                    super.visit(expr);
                }

                @Override
                public void visit(GreaterThanEquals expr) {
                    inspectComparison(expr.getLeftExpression(), expr.getRightExpression(), false,
                            equalityCols, rangeCols, nonSargable);
                    super.visit(expr);
                }

                @Override
                public void visit(MinorThan expr) {
                    inspectComparison(expr.getLeftExpression(), expr.getRightExpression(), false,
                            equalityCols, rangeCols, nonSargable);
                    super.visit(expr);
                }

                @Override
                public void visit(MinorThanEquals expr) {
                    inspectComparison(expr.getLeftExpression(), expr.getRightExpression(), false,
                            equalityCols, rangeCols, nonSargable);
                    super.visit(expr);
                }

                @Override
                public void visit(Between expr) {
                    if (expr.getLeftExpression() instanceof Column col) {
                        rangeCols.add(col.getColumnName());
                    } else if (containsColumn(expr.getLeftExpression())) {
                        nonSargable.add(expr.toString());
                    }
                    super.visit(expr);
                }

                @Override
                public void visit(InExpression expr) {
                    if (expr.getLeftExpression() instanceof Column col) {
                        equalityCols.add(col.getColumnName());
                    } else if (containsColumn(expr.getLeftExpression())) {
                        nonSargable.add(expr.toString());
                    }
                    super.visit(expr);
                }

                @Override
                public void visit(LikeExpression expr) {
                    if (expr.getRightExpression() instanceof StringValue sv) {
                        String val = sv.getValue();
                        if (val.startsWith("%") || val.startsWith("_")) {
                            leadingWildcards.add(expr.toString());
                        } else if (expr.getLeftExpression() instanceof Column col) {
                            rangeCols.add(col.getColumnName());
                        }
                    }
                    if (containsFunctionOrArithmetic(expr.getLeftExpression())) {
                        nonSargable.add(expr.toString());
                    }
                    super.visit(expr);
                }
            });
        }

        if (plainSelect.getOrderByElements() != null) {
            for (OrderByElement obe : plainSelect.getOrderByElements()) {
                if (obe.getExpression() instanceof Column col) {
                    sortCols.add(col.getColumnName());
                }
            }
        }
    }

    private void inspectComparison(
            Expression left,
            Expression right,
            boolean isEquality,
            Set<String> equalityCols,
            Set<String> rangeCols,
            Set<String> nonSargable
    ) {
        if (left instanceof Column col && !(right instanceof Column)) {
            if (isEquality) {
                equalityCols.add(col.getColumnName());
            } else {
                rangeCols.add(col.getColumnName());
            }
        } else if (right instanceof Column col && !(left instanceof Column)) {
            if (isEquality) {
                equalityCols.add(col.getColumnName());
            } else {
                rangeCols.add(col.getColumnName());
            }
        }

        if (containsFunctionOrArithmetic(left) || containsFunctionOrArithmetic(right)) {
            nonSargable.add(left + (isEquality ? " = " : " <op> ") + right);
        }
    }

    private boolean containsFunctionOrArithmetic(Expression expr) {
        if (expr == null) {
            return false;
        }
        final boolean[] found = {false};
        expr.accept(new ExpressionVisitorAdapter() {
            @Override
            public void visit(Function function) {
                if (containsColumn(function)) {
                    found[0] = true;
                }
            }

            @Override
            public void visit(Addition addition) {
                if (containsColumn(addition)) {
                    found[0] = true;
                }
            }

            @Override
            public void visit(Subtraction subtraction) {
                if (containsColumn(subtraction)) {
                    found[0] = true;
                }
            }

            @Override
            public void visit(Multiplication multiplication) {
                if (containsColumn(multiplication)) {
                    found[0] = true;
                }
            }

            @Override
            public void visit(Division division) {
                if (containsColumn(division)) {
                    found[0] = true;
                }
            }
        });
        return found[0];
    }

    private boolean containsColumn(Expression expr) {
        if (expr == null) {
            return false;
        }
        final boolean[] hasCol = {false};
        expr.accept(new ExpressionVisitorAdapter() {
            @Override
            public void visit(Column column) {
                hasCol[0] = true;
            }
        });
        return hasCol[0];
    }

    private static String normalizeWhitespace(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }

    private static final class ParameterizingExpressionDeParser extends ExpressionDeParser {
        private final boolean namedMode;
        private final List<ParameterBinding> bindings;
        private int counter = 0;

        ParameterizingExpressionDeParser(
                SelectDeParser selectDeParser,
                StringBuilder buffer,
                boolean namedMode,
                List<ParameterBinding> bindings
        ) {
            super(selectDeParser, buffer);
            this.namedMode = namedMode;
            this.bindings = bindings;
        }

        private void emitPlaceholder(String type, String value) {
            counter++;
            String name = "p" + counter;
            bindings.add(new ParameterBinding(counter, name, type, value));
            getBuffer().append(namedMode ? ":" + name : "?");
        }

        @Override
        public void visit(StringValue stringValue) {
            emitPlaceholder("STRING", stringValue.getValue());
        }

        @Override
        public void visit(LongValue longValue) {
            emitPlaceholder("INTEGER", String.valueOf(longValue.getValue()));
        }

        @Override
        public void visit(DoubleValue doubleValue) {
            emitPlaceholder("DECIMAL", String.valueOf(doubleValue.getValue()));
        }

        @Override
        public void visit(DateValue dateValue) {
            emitPlaceholder("DATE", String.valueOf(dateValue.getValue()));
        }

        @Override
        public void visit(TimeValue timeValue) {
            emitPlaceholder("TIME", String.valueOf(timeValue.getValue()));
        }

        @Override
        public void visit(TimestampValue timestampValue) {
            emitPlaceholder("TIMESTAMP", String.valueOf(timestampValue.getValue()));
        }

        @Override
        public void visit(HexValue hexValue) {
            emitPlaceholder("HEX", hexValue.getValue());
        }
    }
}
