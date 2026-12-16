# Backend performance measurements (10,000 synthetic employees)

## Environment and method

- **Java runtime**: OpenJDK 20.0.1 (`salary-management-0.0.1-SNAPSHOT.jar`)
- **Database**: SQLite 3.51.3 (file-backed, `journal_mode=WAL`, `foreign_keys=ON`, `transaction_mode=IMMEDIATE`, `busy_timeout=5000`)
- **Dataset**: 10,000 deterministic demo employees (`DEMO-00001`..`DEMO-10000`) and 10,000 opening `salary_change` rows
- **Seed batch size**: 500 rows per JDBC batch (`JdbcTemplate.batchUpdate`) inside one SQLite `IMMEDIATE` transaction
- **HTTP measurement method**: Real Spring Boot JAR running on `127.0.0.1:18080` against the seeded temporary SQLite file; 1 warmup request followed by 5 measured `Invoke-RestMethod` requests per endpoint (`System.Diagnostics.Stopwatch`)

## Seed command timings

| Scenario | Seeding transaction time | Cold JVM + Flyway wall-clock | Result |
|---|---:|---:|---|
| Initial clean seed (10,000 employees + 10,000 history rows) | 2,591 ms | 20,088 ms (Spring startup 15.654 s) | 10,000 inserted, 0 skipped, exit 0 |
| Repeat seed rerun (10,000 existing rows) | 809 ms | 17,925 ms (Spring startup 15.484 s) | 0 inserted, 10,000 skipped, exit 0 |

## API latency on 10,000 seeded employees

| Endpoint & query | Average | Min | Max |
|---|---:|---:|---:|
| Default directory (`GET /api/v1/employees`) | 27.78 ms | 22.38 ms | 40.10 ms |
| Substring search (`GET /api/v1/employees?q=carter`) | 37.94 ms | 27.56 ms | 44.69 ms |
| Combined filter + salary sort (`GET /api/v1/employees?country=IN&department=ENG&currency=INR&minSalary=1000000&maxSalary=3000000&sort=annualAmount&direction=DESC`) | 32.28 ms | 29.08 ms | 37.49 ms |
| Pay summary report (`GET /api/v1/reports/pay-summary`) | 47.05 ms | 41.70 ms | 50.76 ms |
| Salary history (`GET /api/v1/employees/{id}/salary-history`) | 22.31 ms | 15.26 ms | 39.26 ms |
