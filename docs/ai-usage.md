# AI usage

## Backend bootstrap

- Request to Codex. Read the requirements and design in that order, break the assessment into incremental commits, and start with the backend.
- Implementation decision. Start with a runnable Java 21 service and a real HTTP health test. The assessment drafts leave the salary measure, reporting questions, and revision timing open, so the bootstrap has no salary data model or business routes.
- Verification. Compared Git blob hashes for both copied drafts against the originals. Ran the Windows Maven wrapper on Java 21. The integration test started Spring Boot on an ephemeral port and checked that the health endpoint returned HTTP 200 with status `UP`.

## SQLite foundation

- Request to Codex. Use SQLite for the database.
- Implementation decision. Use a file-backed JDBC datasource and Flyway. The design uses integer cents for salary amounts and exact arithmetic for totals that may exceed SQLite's integer range.
- Verification. Run the backend on Java 20 against a temporary SQLite file. The test checks Flyway migration, foreign-key enforcement, WAL mode and the HTTP health endpoint.

## HR login and logout

- Request to Codex. Implement secure login and logout for one configured HR demo account.
- Correction during verification. The first HTTP test found that a custom API authentication entry point suppressed Spring Security's generated login page. Put the JSON API rules and browser login rules in separate filter chains.
- Evidence. The integration tests exercise the generated login flow over HTTP and check session ID rotation, role enforcement, CSRF rejection, and invalidation of the old session after logout.

## Employee registration and detail

- Request to Codex. Add HR-protected employee registration and detail to the existing backend, with exact annual pay, transactional opening history, real SQLite verification, and no Git commit before approval.
- Engineering decisions. Use exact `BigDecimal` conversion to SQLite INTEGER minor units. Use parameterized JDBC for the employee feature and the existing Spring transaction manager for both inserts. Target `employee_code` specifically in the SQLite conflict clause so other database errors keep their original failure behavior.
- Verification. The pre-change Maven test suite ran 17 tests. On December 15, 2026, `.\mvnw.cmd clean verify` built the executable JAR and ran 60 tests. Both runs reported zero failures, errors, or skips. The employee tests exercise precise storage, authorization, concurrent duplicates, and rollback with a SQLite trigger that aborts the history insert.

## Employee directory

- Request to Codex. Add HR-protected employee search, filters, sorting, and server-side pagination. Check query plans on 10,000 synthetic rows and leave the changes uncommitted for review.
- Engineering decisions. Reuse registration's country and currency rules and exact salary parser. Use an immutable query object and one bound predicate set for both count and page. Keep employee-code ties in the requested direction so the currency/salary index can scan forward and backward. Add two indexes after comparing V2 and V3 on SQLite 3.51.3. The comparison showed index searches for the combined country/department and currency/salary queries, while substring matching still scanned.
- Verification. The baseline Maven run passed 60 tests. The first clean build caught a Java 21 collection method in the new integration tests. After correcting it for Java 20, `.\mvnw.cmd clean verify` packaged the executable JAR and ran 105 tests with zero failures, errors, or skips. The added tests cover literal wildcard matching, validation, salary precision and currency isolation, stable pagination, timestamp ordering, and HR access.

## Salary revision

- Request to Codex. Add an HR-protected salary revision using an expected version, exact pay, and transactional append-only history. Exercise rollback and concurrent requests, then leave the changes unstaged for review.
- Engineering decisions. Reuse the existing money and history persistence. Combine the version check and salary update in SQL, and check stale versions before comparing the amounts so replays do not add another entry. Keep SQLite's current transaction settings. The directory and detail endpoints read the current committed salary.
- Verification. The baseline Maven run passed 105 tests. The first clean run exposed a test helper that read an opening history entry's SQL NULL as zero. After correcting that mapper, the revision integration suite passed all 21 tests in a targeted run, and `.\mvnw.cmd clean verify` built the executable JAR with 151 tests passing. The two passing runs included five synchronized two-request races each. The rollback test used a SQLite trigger that aborts only after observing the updated employee version, amount, and timestamp inside the transaction.

## Employee salary history

- Request to Codex. Expose read-only, HR-protected salary history for one employee, with paging, exact signed changes, and an executable API test suite. Leave the implementation unstaged for review.
- Engineering decisions. Share directory pagination validation, arithmetic, and response shape. Keep change calculations in the domain and preserve the JDBC NULL immediately after reading the prior salary. Use the existing employee/version primary key after verifying both query plans on SQLite 3.51.3 with 30,000 synthetic history entries.
- Verification. The baseline Maven run passed 151 tests. `.\mvnw.cmd clean verify` packaged the executable JAR and passed 189 tests with zero failures, errors, or skips. The 38 added cases covered precision, rounding, SQL NULL, validation, employee isolation, fixed-timestamp paging, and expired and revoked token rejection.

## Department JPA migration

- Request to Codex. Migrate department validation to a narrow Spring Data JPA repository and verify it alongside existing SQLite and JDBC behavior.
- Engineering decision. A broader JPA migration was considered and narrowed after reviewing total code size, SQLite storage and conflict constraints, and rollback and concurrency contracts. `DepartmentEntity` and a derived existence query replace the hand-written lookup in this first migration. Employee and salary operations use JDBC under the existing service transactions.
- Verification. `.\mvnw.cmd test` passed all 189 baseline tests. The three targeted JPA integration tests passed. The final `.\mvnw.cmd clean verify` after naming the mapped class `DepartmentEntity` packaged the executable JAR with 198 tests passed and zero failures, errors, or skips. A test-only statement inspector verified one JPA department lookup per registration and filtered directory call. SQLite's query plan used the covering department primary-key index. Tests reopened a populated V3 file, checked that Hibernate and JDBC shared the same connection under `JpaTransactionManager`, and verified both explicit rollback and the existing history-insert failure rollback.

## Currency-separated pay summaries

- Request to Codex. Implement only the HR-protected pay-summary backend, combining country, department and currency filters, preserving exact financial precision and leaving changes unstaged for review.
- Engineering decision. SQLite INTEGER salaries are individually safe in a long, but a valid group total can overflow it. SQLite AVG also introduces floating-point arithmetic. Read only current employee currency and salary minor units through one JDBC callback query, accumulate BigInteger totals per currency, and divide the exact scale-2 BigDecimal total by employee count using HALF_UP once. Keep the domain independent of Spring. Reuse existing catalog validation and the directory's exact-code behavior. Joining salary history would inflate headcount, so the report reads employee only.
- Verification approach. Run pure mathematical and filter-validation unit tests, then real HTTP tests against an isolated SQLite file. Test the original INR worked example before and after revision, USD currency isolation, five revisions counted once, average rounding, empty results, all filter combinations, JWT failures and a failed revision transaction. A batched fixture of 1,000 maximum salaries verifies the exact total 99999999999999990.00. A separate 10,000-row fixture captures the actual JDBC SQL, verifies one compensation query and released pooled resources, and examines five SQLite query plans after ANALYZE. Existing indexes support these plans, so no migration or additional index is introduced.
- Correction during verification. The first targeted run passed all 26 unit tests and 29 of 30 integration cases. Its department-filter case incorrectly expected INR from an OPS employee to appear in ENG results. Correct the expected currency set and strengthen the matrix to assert every monetary statistic, including independent IN, US and GB requests.
- Final verification. The unchanged baseline passed 214 tests. `.\mvnw.cmd clean verify` packaged the executable JAR and passed 272 tests with zero failures, errors or skips in 1 minute 56 seconds. Surefire reports contain 143 unit tests and 129 Spring integration tests, including 26 new reporting unit cases and 32 new HTTP/SQLite cases. The five query plans were reproduced in the final run. No source changes were needed to the existing employee, authentication, database migration or security implementations.

## Employee reference catalogs

- Request to Codex. Implement `GET /api/v1/catalogs` returning HR-protected countries, currencies, and departments sorted by code ascending, reusing authoritative domain/database sources and leaving all changes unstaged for review.
- Engineering decisions. Consolidated supported country and currency codes and labels into `SupportedCountry` and `SupportedCurrency` enums in `employee.domain` and delegated `Employee.supportsCountry` and `AnnualSalary.supportsCurrency` to them so registration, directory search, salary validation, pay reporting, and catalogs share one definition without duplicating lists or adding static DB tables. Extended `DepartmentRepository` with `findAllByOrderByCodeAsc()` on `@Immutable DepartmentEntity` so departments remain database-driven and sorted at the SQLite level. Kept `catalog.application.GetCatalogs` independent of `catalog.web` DTOs and protected `/api/v1/catalogs` under the existing HR JWT scope.
- Correction during verification. The first full verify run failed on `CatalogIntegrationTest` SQL capture because a `ThreadLocal` `StatementInspector` missed queries executed on Tomcat's HTTP worker thread. Switched the test capture to a volatile recording flag over `CopyOnWriteArrayList` and verified the single `select de1_0.code,de1_0.name from department de1_0 order by de1_0.code` query using `sqlite_autoindex_department_1` with no `TEMP B-TREE` sort.
- Verification. Baseline `.\mvnw.cmd test` passed 272 tests; final `.\mvnw.cmd clean verify` packaged the JAR and passed 282 tests (5 new catalog unit tests and 5 new catalog integration tests) with zero failures, errors, or skips.

## Deterministic 10,000-employee demo seed

- Request to Codex. Implement an explicit, repeatable, JDBC-batched 10,000-employee demo seed (`--spring.profiles.active=demo,seed --spring.main.web-application-type=none` and `scripts/seed-demo.ps1`) with strict environment isolation, idempotency, conflict detection, and real SQLite/API verification, leaving all changes unstaged for review.
- Engineering decisions. Registered `SeedEnvironmentGuard` as an `ApplicationContextInitializer` in `META-INF/spring.factories` so non-demo/default/production database targets and missing `demo`/`acme.seed.enabled` settings fail before HikariCP or Flyway opens any SQLite file. Conditionally enabled `SecurityConfiguration.apiSecurity` on `@ConditionalOnWebApplication(type = SERVLET)` so the non-web seed CLI starts cleanly without Tomcat. Used per-index `SplittableRandom` seeds and integer minor-unit math in `DemoEmployeeGenerator` plus 500-row `JdbcTemplate.batchUpdate` inserts and batch identity/opening-history verification in `DemoEmployeeSeeder` inside one `IMMEDIATE` SQLite transaction.
- Corrections during verification. Caught a non-hex character in the seed constant (`0x5EED_ACME_2026L` -> `0x5EED_ACE0_2026L`), fixed a duplicate surname in the India name pool, switched `DemoSeedResult` unmodifiable distribution maps to `Collections.unmodifiableMap(new LinkedHashMap<>(...))` so summary output preserves `IN/US/GB` order, and verified both non-web CLI startup/rejection and 10,000-row HTTP API timings against the packaged JAR.
- Verification. Baseline `.\mvnw.cmd test` passed 282 tests; final `.\mvnw.cmd clean verify` packaged the JAR and passed 311 tests (15 new unit tests and 14 new SQLite/HTTP integration tests) with zero failures, errors, or skips. Real JAR CLI benchmarks seeded 10,000 employees + histories in 2,591 ms (repeat rerun skipped all 10,000 in 809 ms), and localhost API averages across 5 runs on the 10,000-row DB ranged from 22.31 ms (history) to 47.05 ms (pay summary).

## Automatic cross-platform startup seeding

- Request. Automatically and idempotently seed the 10,000-employee dataset on application startup while ensuring the setup runs consistently across macOS, Windows, and Linux.
- Engineering decisions. Enabled `acme.seed.on-startup=true` in `backend/src/main/resources/application.properties` and updated `DemoSeedRunner` (`ApplicationRunner`) to run `DemoEmployeeSeeder.seed()` once on startup whenever enabled and no non-demo deployment profile (`prod`, `production`, `staging`, `live`) is active, while keeping `SeedEnvironmentGuard` enforcement intact for the explicit `seed` CLI profile. Placed `acme.seed.on-startup=false` inside `backend/src/test/resources/config/application.properties` so test suites inherit main SQLite WAL/IMMEDIATE/busy_timeout and Flyway properties without shadowing `application.properties`, while startup-seeding integration tests override `--acme.seed.on-startup=true`. Normalized Windows and POSIX separators in `SeedEnvironmentGuard` and added `scripts/seed-demo.sh` (LF line endings via `.gitattributes`) alongside `scripts/seed-demo.ps1`.
- Verification. Verified startup auto-seeding and idempotency in `DemoSeedIntegrationTest`, unit rules in `DemoSeedRunnerTest` and `SeedEnvironmentGuardTest`, and packaged-JAR startup smoke checks across two boots against a shared SQLite database (`inserted=10000` in `2883 ms` on first boot, `inserted=0, skipped=10000` in `1666 ms` on restart; `GET /api/v1/employees` returning `totalElements=10000`). Full `.\mvnw.cmd clean verify` passes 327 tests with zero failures, errors, or skips.

## Demo account isolation and reviewer provisioning

- Request. Isolate documented demo HR accounts to explicit demo configurations and support externalized reviewer provisioning with safe upgrades for existing databases.
- Engineering decisions. Replaced the SQL inserts in `R__seed_demo_hr_accounts.sql` with a no-op `SELECT 1;` so existing `flyway_schema_history` entries validate without failing or modifying `V1`–`V3`. Added `DemoAccountProperties`, `ReviewerAccountProperties`, `UsernamePolicy`, and `AppUserProvisioner` running inside a Spring transaction after Flyway: default/non-demo startup creates zero accounts unless externalized `acme.security.reviewer.username` and 60-character BCrypt `password-hash` are provided, preserves manually updated passwords via `ON CONFLICT (username) DO NOTHING`, refuses demo accounts alongside `prod`/`production`/`staging`/`live`, and retires only exact unrotated legacy demo hashes when upgrading non-demo databases.
- Verification. Added 16 unit tests (`AppUserProvisionerTest`) and 7 isolated SQLite integration tests (`AccountProvisioningIntegrationTest`) covering fresh empty DBs, `demo` profile, `prod` reviewer provisioning, incomplete/plaintext config rejection, password preservation on restart, real Flyway legacy DB upgrades, and the 10,000-employee `demo,seed` CLI workflow. Targeted suite passed 49 tests and full `.\mvnw.cmd clean verify` passes 350 tests with zero failures, errors, or skips.
