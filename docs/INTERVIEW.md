# Design Decisions & Trade-Offs (Interview Notes)

## 1. AST-Based Parameterization (JSqlParser & Jackson) vs. Regex
- **Decision**: Used **JSqlParser** for SQL and **Jackson** tree traversal for MongoDB pipelines instead of regex string replacement.
- **Why**: Regexes break on string literals containing keywords/quotes, nested subqueries, and MongoDB field references like `"$amount"` (which look like strings but are actually field paths, not literals). AST traversal lets us extract exact `ParameterBinding` types, normalize whitespace, and detect non-sargable predicates (`LOWER(col)`, `col + 1`) accurately.
- **Trade-off**: Slightly heavier dependency footprint than regex, and exotic vendor-specific SQL extensions may require `SELECT` syntax supported by JSqlParser.

## 2. Safety Before `EXPLAIN ANALYZE`
- **Decision**: `SafetyGuard` validates and rejects `DROP`, `DELETE`, `UPDATE`, `INSERT`, `ALTER`, `TRUNCATE`, stacked `;` statements, and MongoDB `$out` / `$merge` **before** any database connection or `EXPLAIN ANALYZE` call.
- **Why**: Unlike plain `EXPLAIN`, `EXPLAIN ANALYZE` actually executes the statement. Running `EXPLAIN ANALYZE DELETE FROM orders` would delete rows unless wrapped and blocked first.
- **Trade-off**: Restricts profiling strictly to `SELECT` queries and read-only aggregation pipelines.

## 3. Shared Core Library for CLI & Web UI
- **Decision**: `QueryProfilerService` is a plain Java service with zero Spring/picocli coupling, invoked by both `picocli` commands (`ParameterizeCommand`, `ProfileCommand`, `CheckCommand`) and `ProfilerController` (`/api/parameterize`, `/api/analyze`).
- **Why**: Guarantees identical parameterization hashes, anti-pattern detection, and index DDL between local developer CLI, CI gates, and the Web UI.

## 4. ESR (Equality -> Sort -> Range) Index Ordering
- **Decision**: `IndexAdvisor` orders composite index columns as `Equality -> Sort -> Range` and never executes DDL without explicit `--apply-index` / `confirmApply=true`.
- **Why**: Placing equality columns first narrows the B-Tree slice; placing sort columns next can eliminate expensive `Sort` / `Filesort` / in-memory `SORT` stages; range columns come last. Auto-creating indexes in production can lock tables or bloat writes, so explicit opt-in is mandatory.

## 5. Offline Plan Fixtures + Live DB Profiling
- **Decision**: `PlanParser` normalizes PostgreSQL, MySQL, and MongoDB `EXPLAIN` JSON from either live connections or saved JSON fixtures.
- **Why**: Enables deterministic unit tests, fast GitHub Actions CI gates without requiring 3 database containers on every PR, and an interactive Railway Demo Mode.
