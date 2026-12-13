# Manual Deployment Steps (Railway Demo)

This project includes `Dockerfile` and `railway.json` for one-click container deployment of the Web UI & REST API in **Demo Mode** (with curated PostgreSQL, MySQL, and MongoDB query/plan fixtures).

## 1. Deploy to Railway
1. Create a new project in [Railway](https://railway.app/) and connect the GitHub repository `Siva6918/SQL-NoSQL-Query-Migrator-Performance-Profiler`.
2. Railway will automatically detect `railway.json` and build using `Dockerfile`.
3. Set the following environment variables in Railway Service Settings:
   - `DEMO_MODE=true`
   - `QUERY_TIMEOUT_SECONDS=10`
   - `MAX_EXAMINED_RATIO=10.0`
   - `SLOW_QUERY_THRESHOLD_MS=100.0`
   *(Railway automatically injects `PORT`; `application.yml` binds `server.port=${PORT:${SERVER_PORT:8080}}`.)*
4. Wait for the health check on `/api/health` to pass and open the generated public URL.

## 2. Optional: Local Full-Stack Benchmarking with Docker Compose
To run live profiling and before/after index benchmarks against seeded PostgreSQL, MySQL, and MongoDB containers:
```bash
cp .env.example .env
docker compose up -d
```
Never commit `.env` or production database credentials.
