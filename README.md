# SQL / NoSQL Query Migrator & Performance Profiler

Repeated, unoptimized ad-hoc queries cause full table/collection scans, slow dashboards, and high database CPU/I/O cost.  
This tool parses and parameterizes ad-hoc **SQL** (`PostgreSQL`, `MySQL`) and **MongoDB** aggregation pipelines into reusable templates, safely profiles execution plans (`EXPLAIN ANALYZE` / `explain("executionStats")`), detects performance anti-patterns, and generates exact index DDL—available via both a **picocli CLI** (with CI gate) and a **Spring Boot Web UI & REST API**.

## Architecture

```mermaid
flowchart LR
    CLI["picocli CLI (parameterize / profile / check)"] --> Core["Core Profiler Service"]
    Web["Spring Boot Web UI & REST API"] --> Core
    Core --> Guard["SafetyGuard (Read-Only, Reject Destructive, Mask URIs)"]
    Guard --> SqlParser["SqlParameterizer (JSqlParser AST)"]
    Guard --> MongoParser["MongoPipelineParameterizer (Jackson AST)"]
    Core --> Profilers["Live Profilers (Postgres / MySQL / MongoDB) & PlanParser"]
    Profilers --> Detector["AntiPatternDetector (Seq Scan, Ratio, Non-Sargable, Sort)"]
    Detector --> Advisor["IndexAdvisor (ESR Composite & Functional DDL)"]
```

## Features

- **SQL & MongoDB Parameterization**:
  - Parses `SELECT` queries via **JSqlParser**, replaces string/numeric/date literals with `?` and `:pN` placeholders, normalizes whitespace, and computes a deterministic SHA-256 `templateHash`.
  - Parses MongoDB aggregation pipelines (`$match`, `$sort`, `$group`, `$lookup`, `$limit`), preserves `$field` references, parameterizes literals, and computes a deterministic SHA-256 hash.
- **Execution Plan Profiling**:
  - **PostgreSQL**: `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` over JDBC.
  - **MySQL**: `EXPLAIN FORMAT=JSON` + `EXPLAIN ANALYZE` over JDBC.
  - **MongoDB**: `explain("executionStats")` via `mongodb-driver-sync`.
  - **Offline Fixture Mode**: Analyze saved `EXPLAIN` JSON files in CI or Demo Mode without a live database.
- **Anti-Pattern Detection**:
  - Full scans: `Seq Scan` (Postgres), `ALL` (MySQL), `COLLSCAN` (MongoDB).
  - High examined-to-returned row/doc ratio.
  - Non-sargable predicates (`LOWER(col)`, `YEAR(created_at)`, `col + 1 > ...`, `$expr`) and leading wildcards (`LIKE '%foo'`, unanchored `$regex`).
  - In-memory sorts (`Sort`, `Filesort`, `SORT`) and missing composite indexes.
- **Index Advisor & Explicit Opt-In Verification**:
  - Generates exact `CREATE INDEX ...` or `db.<collection>.createIndex(...)` DDL using Equality-Sort-Range (ESR) ordering.
  - **Never** applies an index automatically; requires `--apply-index` (CLI) or `applyIndex=true & confirmApply=true` (API).
- **CI Quality Gate (`check`)**:
  - Exits with code `2` if a full scan, high-severity anti-pattern, or slow query exceeding `--max-time-ms` is detected.

## Safety Guarantees

1. **Read-Only by Default**: Uses `conn.setReadOnly(true)` and `SET TRANSACTION READ ONLY` (PostgreSQL) / `SET SESSION TRANSACTION READ ONLY` (MySQL).
2. **Pre-Execution Destructive Blocking**: Rejects `DROP`, `DELETE`, `UPDATE`, `INSERT`, `ALTER`, `TRUNCATE`, `GRANT`, `REVOKE`, multi-statement SQL, and MongoDB `$out` / `$merge` **before** running `EXPLAIN ANALYZE`.
3. **Timeouts Enforced**: Sets `statement.setQueryTimeout(...)`, PostgreSQL `statement_timeout`, MySQL `max_execution_time`, and MongoDB `maxTimeMS`.
4. **Credential Masking**: Passwords in JDBC and MongoDB URIs are masked (`****`) in logs and reports.

## Quick Start

### 1. Build & Run Tests
```bash
mvn test package
```

### 2. Run the Web UI & REST API
```bash
java -jar target/sql-nosql-query-profiler-1.0.0.jar
# Open http://localhost:8080
```

### 3. Use the CLI
```bash
# Parameterize an ad-hoc SQL query
java -jar target/sql-nosql-query-profiler-1.0.0.jar parameterize \
  --engine postgres \
  --query "SELECT id, total_amount FROM orders WHERE customer_id = 42 AND status = 'PAID' ORDER BY created_at DESC LIMIT 20"

# Run CI Gate against a plan fixture (exits 2 on Seq Scan, 0 on Index Scan)
java -jar target/sql-nosql-query-profiler-1.0.0.jar check \
  --engine postgres \
  --query "SELECT id, total_amount FROM orders WHERE customer_id = 42 AND status = 'PAID' ORDER BY created_at DESC LIMIT 20" \
  --plan-file samples/pg_seq_scan.json \
  --max-time-ms 100
```

### 4. Spin Up Seeded PostgreSQL, MySQL & MongoDB (Docker Compose)
```bash
cp .env.example .env
docker compose up -d
```

## Limitations

- SQL parameterization targets read-only `SELECT` statements; write/DDL queries are intentionally blocked.
- Live `EXPLAIN ANALYZE` executes the `SELECT` query inside a rolled-back read-only transaction (subject to timeout); if a query has side-effecting volatile functions, use offline fixture mode or `EXPLAIN` without `ANALYZE`.
- Index recommendations use single-query ESR heuristics and do not model global write-amplification across all workloads.
