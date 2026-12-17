# ACME salary management | Implementation design

**Audience.** A Java/Angular engineer or a coding model working one feature at a time. Read Salary-Requirements.md first. This design specifies a proposed release. The hiring brief fixes the persona, scale, end-to-end delivery, seed, tests, AI usage and review artifacts. Salary semantics, workflows and reporting choices need product confirmation. No implementation, performance measurement or deployment is claimed here.

## 1. Product decisions to settle

| Ask Incubyte | Working proposal | What changes if the answer differs |
|---|---|---|
| What does one salary amount represent? | Gross annual base pay in the employee’s agreed currency. | Add pay frequency or compensation components before defining totals. |
| Which questions should the manager answer? | Current pay range, average, total and headcount by currency, filtered by country and department. | Revise the report contract and worked examples first. An org-wide monetary figure requires a reporting currency and rate policy. |
| Is the date of a revision always today? | Changes apply on save. Retain the recorded time and actor. | Backdating or scheduling needs effective intervals, overlap rules, and an as-of query. |
| Which employee and spreadsheet workflows are required? | Register, find and revise. Seed the initial workforce. | Import needs a template, duplicate policy and row error feedback. Transfers and departures change reporting membership. |
| How should reviewers gain access? | One privately shared HR demo login, synthetic data only. | SSO or separate roles change identity setup and authorization tests. |

If an answer is missing, keep the relevant proposal marked pending. The candidate approves the revised scope before handing a build phase to a model.

## 2. Architecture and boundaries

Use one Spring Boot application, one Angular SPA and SQLite. Serve the built Angular assets and API from the same origin. At 10,000 employees a single relational transaction can protect both the current salary and its history. A filtered read of current salaries can answer pay questions immediately after a committed edit. Independently deployed services would introduce a second consistency problem without an identified scaling need.

| Boundary | Owns | Depends on |
|---|---|---|
| Angular feature pages | Routes, form state, accessibility, request cancellation and user feedback | Typed API clients |
| REST controllers and exception advice | HTTP validation, authenticated identity, DTO mapping and error status | Application use cases |
| Employee application service | Employee registration, detail lookup and atomic salary revision | EmployeeStore, SalaryHistoryStore, injected Clock |
| Domain values | Salary amount validation and currency compatibility; immutable salary value | Java standard types |
| Reporting query service | Filter validation and report DTOs | SalaryReportRepository |
| Catalog query service | Aggregate country, currency, and department options | SupportedCountry, SupportedCurrency, DepartmentRepository |
| SQLite adapters | Reference-data lookups, parameterized queries, projections, conditional updates and append-only history writes | Spring Data JPA, Spring JDBC and a shared pooled DataSource |
| Spring configuration | Bean wiring, transaction boundaries, authentication and migrations | Concrete adapters, Flyway, Spring Security |

**Package map.** Use a Maven backend under backend/ with feature packages catalog (application, web), employee (domain, application, web, persistence), reporting (application, web, persistence), seed, and configuration (security, clock). Keep employee reads and writes in the employee feature. Put migrations under src/main/resources/db/migration. Under frontend/src/app use standalone Angular 21 feature folders (features/auth/, features/employees/, features/reports/), shared infrastructure (core/config/, core/http/), layout/, and src/styles/ SCSS tokens/Material M3 theme. Keep docs/requirements.md, docs/design.md and docs/ai-usage.md near the root. Pick mutually supported, pinned framework and build-tool versions at kickoff and commit the wrappers and lockfile (`backend/mvnw*`, `frontend/package-lock.json`). Java 20 is the backend build target and Angular 21.2.x (compatible with Node 22.13.0) is the frontend target.

**Hybrid persistence.** Spring Data JPA handles authentication and department reference-data lookups through narrow repository interfaces. Spring JDBC handles targeted conflicts on employee registration, dynamic employee search, version-checked salary revisions, and salary history. JDBC also suits explicit query projections for complex reporting and future batch processing. Flyway owns schema management. The application services define transaction boundaries, and JPA and JDBC participate through the same datasource and Spring transaction manager.

### Design patterns and SOLID in practice

| Principle or pattern | Concrete decision | Review check |
|---|---|---|
| Single responsibility | AnnualSalary validates money, ReviseSalary orchestrates the change, and the SQL adapter persists it. | Changing HTTP field names cannot change salary calculations. |
| Open/closed | A separate read projection serves pay analytics. A future report can introduce its own reader while reusing the employee write path. | Adding a report does not modify the revision transaction. |
| Liskov substitution | A store contract defines missing rows, version conflicts and successful updates. | A test fake and JDBC adapter obey the same observable contract. Exercise actual locking with SQLite. |
| Interface segregation | SalaryReportReader exposes only aggregate reads. Employee writes and history reads have explicit methods. | The reporting service cannot issue employee updates through its dependency. |
| Dependency inversion | Use cases receive feature-specific ports and a Clock via constructors. Spring wires JDBC adapters. | Unit tests construct use cases directly with a fixed clock. |
| Repository, value object, application service | Hide SQL behind narrow ports, keep amount and currency together, and delimit a write transaction at the public service method. | A controller never edits rows or calculates report totals. |

A class can implement multiple small ports. Introduce an interface where a caller needs a stable boundary. Use plain methods for a single calculation. This design needs neither a generic CRUD base class nor a factory for each entity.

## 3. Data model and invariants

| Table | Columns and constraints |
|---|---|
| department | code TEXT PK (up to 24 characters), label TEXT unique (up to 80 characters). Initial catalog ENG, OPS, SALES. |
| employee | id TEXT PK (canonical UUID); employee_code TEXT unique (up to 20 characters); display_name TEXT (up to 100 characters); country_code TEXT (2 characters); department_code TEXT FK; currency TEXT (3 characters); annual_cents INTEGER; version INTEGER; updated_at TEXT (UTC ISO-8601). All required. |
| salary_change | employee_id TEXT FK, version INTEGER, previous_salary_minor INTEGER nullable for registration, new_salary_minor INTEGER, currency TEXT, reason TEXT (up to 240 characters), changed_at TEXT (UTC ISO-8601), changed_by TEXT (up to 100 characters). Composite PK (employee_id, version). |

**Money.** Proposed catalog for the demo is INR, USD and GBP, with two decimal places. Accept plain positive decimal strings with up to 14 integer digits and up to two fractional digits. Reject scientific notation, grouping separators, excess scale, zero and negatives. Validate before converting to integer cents. Use STRICT SQLite tables and CHECK constraints to enforce lengths, catalogs and ranges. Use BigDecimal in Java and strings for transport. Return two decimal places. For reporting, round the mean once to two places using HALF_UP. Use BigInteger for totals because a group of valid salaries can exceed the SQLite 64-bit integer sum range.

**Identity.** Generate the UUID on the server. Normalize employee code to trimmed uppercase and require [A-Z0-9-] of length 1–20. Display names are trimmed, nonblank and may repeat. Country codes in the proposed demo catalog are IN, US and GB. Validate country and currency independently so an INR salary in the US remains representable. Currency and employee code are fixed after registration. Name, country and department can be corrected through a version-checked profile edit. Define supported countries (`SupportedCountry`) and currencies (`SupportedCurrency`) once in the domain so `GET /api/v1/catalogs` and backend validation share one source of truth without exposing arbitrary worldwide codes or adding static lookup tables, while reading departments dynamically from SQLite via `DepartmentRepository`. The frontend consumes `/api/v1/catalogs` so dropdown options stay aligned with backend validation. Enforce the same catalogs and positive amount constraints in the database. A registration starts at version 1 with one history row.

**History.** Save previous and new values, currency, new employee version, UTC instant from the injected Clock, and the authenticated principal. Trim reasons, require 1–240 characters. A registration uses the fixed reason “Starting salary”. Reject a revision with an unchanged numeric amount. Updating a historical row is outside the application contract.

**Access paths.** Primary keys support detail and history. Unique employee_code supports exact identity and the default directory order. The directory uses indexes on (country_code, department_code, employee_code) and (currency, annual_salary_minor, employee_code) for common filter and sort combinations. Queries bind all filter values and treat search characters literally. Leading-wildcard substring search may scan and only folds ASCII case.

**Reading history.** One read-only Spring transaction verifies the employee exists, counts rows for that UUID, and fetches only the requested SQL page. Version gives a stable, unique order for each employee even when revisions share a timestamp. On SQLite 3.51.3, `EXPLAIN QUERY PLAN` on 30,000 synthetic history rows showed the composite primary-key index serving the employee-scoped count as a covering index and the descending page without a temporary sort. The version order is stable within a response. New revisions between offset-page requests can shift page boundaries.

The history row stores the recorded salaries and audit details. The domain computes the exact signed difference and a two-decimal `HALF_UP` percentage from those stored values. This keeps derived values consistent with their source amounts and avoids duplicating them in storage. Classification uses the exact difference before rounding. The opening row preserves SQL NULL for the prior salary, and both derived fields remain null.

## 4. Write workflow and consistency

1. Authenticate the caller, validate the request DTO and resolve the actor server-side.
2. For registration, begin a transaction, insert the employee and its version-1 history using one timestamp, then commit. Map duplicate code to a conflict, including a race between two registrations.
3. The revision service opens one Spring transaction before reading the employee. SQLite uses WAL and IMMEDIATE transactions with a five-second busy timeout. SQLite serializes writers, so the second writer can read the version committed by the first. Return 404 for a missing employee and check expectedVersion before comparing amounts, so a stale retry with the same amount returns 409.
4. Validate the new salary in the existing currency. Execute one JDBC update matching both employee ID and expected version. Set amount, timestamp and version = version + 1. The database predicate makes checking the version and changing the record one atomic operation. Zero updated rows after the initial lookup means the expected state no longer matches and returns a conflict. Database or transaction failures follow the internal-error path.
5. Append history on the same Spring-managed connection using the previous amount, new version, authenticated actor, and the exact UTC timestamp written to the employee. A write failure rolls back both operations. After losing a response, resending an already committed request with its original version returns 409 without another change. The client reloads employee details and lets HR review the latest data before submitting a new revision.
6. Two tabs reading version 4 and submitting different amounts can produce only one version 5. The losing tab retains its draft and shows the persisted value for comparison. HR explicitly decides whether to submit again.

## 5. REST contract

Base path /api/v1. All business routes require the HR role. Amounts below are JSON strings. Times are UTC ISO-8601 strings. Use zero-based pages, default size 25 and maximum 100. Reject negative pages or invalid sizes with 400. A valid page beyond the end returns an empty items array. List envelopes use items, page, size, totalElements, totalPages, hasNext, and hasPrevious.

| Method and path | Input | Success |
|---|---|---|
| GET /catalogs | None | 200 with countries, currencies and departments, each an array of {code,label}. |
| GET /employees | Optional q (trimmed, max 100, literal substring of name or code with ASCII case folding), country, department, currency, minSalary, maxSalary, page, size, sort, direction. Combine supplied filters with AND. Salary bounds and salary sorting require currency. | 200 paged EmployeeView with totalPages, hasNext, and hasPrevious, ordered by employeeCode ascending by default. |
| POST /employees | employeeCode, displayName, country, department, currency, annualAmount | 201 EmployeeView, Location points to the new detail endpoint. |
| GET /employees/{id} | UUID | 200 EmployeeView. |
| PUT /employees/{id}/profile | displayName, country, department, expectedVersion | 200 updated EmployeeView. Matching no-op retains version and timestamp. |
| POST /employees/{id}/salary-revisions | annualAmount, reason, expectedVersion (positive integer) | 200 updated EmployeeView. |
| GET /employees/{id}/salary-history | Optional page and size, using directory defaults and limits. | 200 with the directory page envelope and items containing version, previousAmount, newAmount, currency, changeAmount, changePercentage, changeType, reason, changedBy, and changedAt, ordered by descending version. Missing employee gives 404. |
| GET /reports/pay-summary | Optional country, department, currency, combined with AND | 200 {groups:[…]} with one row per represented currency in currency-code order. Empty match gives an empty array. |

EmployeeView fields are id, employeeCode, displayName, country, department, currency, annualAmount, version, createdAt and updatedAt. Use one error envelope {code,message,fieldErrors}, where fieldErrors maps field names to messages and defaults to an empty object. Use 400 VALIDATION for malformed JSON, missing/invalid fields, or oversized login inputs (username trimmed to 1–64 `[a-zA-Z0-9._-]` characters; password 1–72 UTF-8 bytes compatible with BCrypt without truncation or whitespace trimming), 401 UNAUTHENTICATED (identical generic body for unknown users and wrong passwords), 403 FORBIDDEN, 404 EMPLOYEE_NOT_FOUND, 405/415 REQUEST_ERROR, 409 DUPLICATE_EMPLOYEE_CODE or 409 STALE_VERSION, 429 TOO_MANY_REQUESTS with a `Retry-After` header, 500 INTERNAL_ERROR for unexpected/non-transient backend failures, and 503 SERVICE_UNAVAILABLE for transient unavailability. Map an unchanged revision to 400 with an annualAmount error. Authentication components share validated `JwtProperties` defaults and whitespace-normalized `requiredScope`. Keep database exceptions and stack traces server-side.

**Sample revision request** for an employee currently at version 1 with INR 600000.00

```json
{"annualAmount":"720000.00","reason":"Annual compensation review","expectedVersion":1}
```

**Sample report** after that revision, with a second employee earning INR 900000.00

```json
{"groups":[{"currency":"INR","employeeCount":2,"totalAnnualPay":"1620000.00","minAnnualPay":"720000.00","averageAnnualPay":"810000.00","maxAnnualPay":"900000.00"}]}
```

**Implemented pay summaries.** `SalaryReportController` delegates to `GetPaySummary`, which validates country and currency through the existing domain catalogs and department through `DepartmentRepository`. Filters follow the directory's exact-code rules. Omitted filters are unrestricted, while blank, lowercase, padded or unknown codes produce field-specific validation errors. Country and currency are independent.

`SalaryReportRepository` uses one parameterized `JdbcClient` query selecting only `currency` and `annual_salary_minor` from `employee`. Current employee rows are the reporting source of truth. Salary history is never joined, so revisions cannot multiply headcount. A read-only application transaction includes department validation and the compensation query under the existing SQLite configuration. Reports requested after a successful revision observe its committed salary. A failed revision leaves the prior summary intact.

`PaySummaryAccumulator` processes each row through a `RowCallbackHandler`. `JdbcClient` closes the result set and statement and releases the connection through Spring transaction management. The application keeps one statistics accumulator per represented currency and does not collect employee rows. Counts, individual amounts, minimum and maximum use `long`. Totals use `BigInteger` minor units because valid combined salaries can exceed the signed 64-bit range. Totals become `BigDecimal` at scale 2. Average is total divided by count, rounded once to scale 2 with `HALF_UP`. SQLite `SUM`, SQLite `AVG` and floating-point arithmetic are not used. Aggregate totals do not pass through the individual `AnnualSalary` maximum validation.

The domain has no Spring or JDBC dependencies. The response DTO formats all monetary values with `toPlainString()` and preserves two fractional digits. Currency groups are sorted after aggregation. Work is O(n + k log k) with O(k) accumulator state for n matching employees and k represented currencies. The current three-currency catalog makes this O(n) processing. An empty match produces `groups=[]`.

**Report query plans.** A real SQLite 3.51.3 integration fixture inserts 10,000 synthetic employees in one transaction and runs `ANALYZE`. Country cycles every row, department every three rows and currency every nine rows so the filter dimensions are independent. `EXPLAIN QUERY PLAN` of the actual captured report SQL showed the following access paths. Plans describe this fixture and are not latency benchmarks.

| Report filter | Observed access path |
|---|---|
| None | SCAN using covering `employee_currency_salary_code_idx` |
| Country | SEARCH using `employee_country_department_code_idx (country_code=?)` |
| Department | SEARCH using `employee_country_department_code_idx (ANY(country_code) AND department_code=?)` |
| Currency | SEARCH using covering `employee_currency_salary_code_idx (currency=?)` |
| Country and department | SEARCH using `employee_country_department_code_idx (country_code=? AND department_code=?)` |

The department-only plan skips across country prefixes of the existing composite index. The unfiltered scan is appropriate because every current salary contributes. No additional index is introduced. The integration test verifies one JDBC compensation query for each of these requests and zero active pooled connections after each completed report.

## 6. Angular interaction design

| Route / component | Interaction and state |
|---|---|
| /employees · EmployeeDirectoryPage | Default landing page. Search, country, department, currency, and currency-gated `minSalary`/`maxSalary` bounds above a paged table (`25/50/100`) with code, name, country, department, currency and right-aligned annual base pay. Sync non-sensitive filters (`country`, `department`, `currency`, `page`, `size`, `sort`, `direction`) via validated query parameters while keeping `q` and salary bounds strictly in memory (`DirectoryStateService`). Reset page on criteria change, debounce typing (300 ms), cancel superseded reads with `switchMap`, and preserve filters on return from detail or browser Back. |
| /employees/new · EmployeeRegisterPage | Reactive form with normalized code (`[A-Z0-9-]`), independent labeled catalog selectors (`country`, `department`, `currency`), and text-based scale-2 decimal input. Disable repeat submission while pending, confirm unsaved navigation away via `MatDialog`, map `409 DUPLICATE_EMPLOYEE_CODE` onto `employeeCode`, and offer directory lookup on uncertain outcomes. On `201` navigate to detail with confirmation state. |
| /employees/:id · EmployeeDetailPage | Show current pay, currency, UTC audit timestamps and record version. Render `SalaryHistorySection` independently newest-first (explicit backend `changeType` badge, `"Starting salary"` with `—` null deltas, UTC timestamps, independent loading/retry so history reload errors never mask a saved revision). `SalaryRevisionPanel` collects amount and reason, captures `expectedVersion` when editing begins, previews exact `BigInt` deltas, replaces detail on `200`, and on `409 STALE_VERSION` retains draft inputs, loads latest state, compares Original vs Latest vs Proposed, and locks resubmission until explicit user adoption. |
| /reports · PaySummaryPage | Country, department and currency selectors plus a per-currency table and mobile cards (`employeeCount`, `totalAnnualPay`, `minAnnualPay`, `averageAnnualPay`, `maxAnnualPay`) without cross-currency conversion. Show active scope, explicit annual base pay note, headcount sum, `"View employees"` drill-down into `/employees`, loading, empty, and retry states. |

Use standalone components with `OnPush` change detection, typed reactive forms and feature-scoped HTTP clients. Keep calculations on the server. Display decimal strings without converting large totals to JavaScript Number (`DecimalMoneyPipe` and `BigInt` minor units format individual amounts and multi-billion totals accurately). Provide keyboard-accessible controls, visible focus, table headers, linked error descriptions and live save feedback. On narrow screens swap/scroll cleanly with zero page overflow. Use Angular Signals for local view state paired with RxJS for HTTP cancellation and query streams, omitting NgRx as unnecessary overhead. The completed implementation under `frontend/` (`Angular 21.2.x`, no SSR) adds in-memory JWT session state (`AuthStore` + `/api/v1/session` check, auto-expiry timer, `authGuard`/`guestOnlyGuard`/`rootRedirectGuard`), same-origin Bearer scoping (`authInterceptor` excluding `/api/v1/auth/login`), live cancellable `429 Retry-After` throttling countdown on `/login`, session-scoped `CatalogStore`, `/access-denied` (`403`) and `**` (`404`) recovery, local SVG icons, and an isolated Vitest + Playwright verification suite.

## 7. Demo access, seed and operations

**Authentication design.** Send credentials as JSON to POST /api/v1/auth/login. Spring Security authenticates against bcrypt hashes in SQLite and issues a signed JWT valid for 15 minutes using the shared `Clock` across token issuance, timestamp validation, and revocation. Send the token in the Authorization Bearer header on API calls. HR endpoints require `JwtProperties.requiredScope()`. GET /api/v1/session returns the authenticated actor. A 401 prompts sign-in. POST /api/v1/auth/logout revokes the current token ID on the server. After HTTP 204 the client discards the token. The signing key, revocation store, and `LoginAttemptLimiter` (default 5 failures / 60s window / 60s lock across `(clientIp, lowercaseUsername)`, client IP, and account buckets using `HttpServletRequest.getRemoteAddr()`) are process-local for the single-instance deployment, so restarting invalidates issued tokens and horizontal scaling would require externalizing keys and state. Demo accounts (`hr1`, `hr2`, `hr3`) are provisioned only when `acme.security.demo-accounts.enabled=true` (active under `demo` profile and rejected when `prod`/`production`/`staging`/`live` profiles are active); Flyway keeps `R__seed_demo_hr_accounts.sql` as a no-op (`SELECT 1;`) so existing databases validate cleanly without `V1`–`V3` changes, while non-demo upgrades retire exact unrotated legacy demo hashes and preserve rotated or externally provisioned reviewer accounts (`ACME_SECURITY_REVIEWER_USERNAME`, `ACME_SECURITY_REVIEWER_PASSWORD_HASH`) without overwriting existing hashes on restart. Use synthetic pay records and avoid logging credentials or tokens.

**Seed design.** Provide an explicit non-web CLI demo seed (`--spring.profiles.active=demo,seed --spring.main.web-application-type=none` and `scripts/seed-demo.ps1`) guarded before HikariCP/Flyway initialization by `SeedEnvironmentGuard` so default/production databases and conflicting profiles fail with zero writes. `DemoEmployeeGenerator` derives deterministic names, integer minor-unit salaries (with fractional amounts and bucketed duplicates via `AnnualSalary.fromMinorUnits` across `SupportedCountry`/`SupportedCurrency`), `UUID.nameUUIDFromBytes("acme-demo-employee:" + code)`, and index-derived UTC timestamps for `DEMO-00001` through `DEMO-10000` (`IN: 5000`, `US: 3000`, `GB: 2000`; `ENG: 5000`, `OPS: 3000`, `SALES: 2000`). `DemoEmployeeSeeder` runs in one atomic Spring `@Transactional` SQLite `IMMEDIATE` transaction using `JdbcTemplate.batchUpdate` (`500` rows per batch) rather than JPA entity graphs or REST calls to avoid persistence-context bloat and commit overhead while keeping all inserts compatible with Hibernate mappings. Per batch, it bulk-validates existing `(employee_code, id)` mappings and opening `salary_change` (`version = 1`) existence, skipping valid existing records (preserving HR revisions and manual employees) and failing with rollback on identity conflicts or missing opening history. See [performance.md](performance.md) for measured timings.

**Deployment design.** Build the Angular bundle in CI, copy it into Spring static resources, package one runnable application image and run a single instance with a persistent local volume for the SQLite database and its companion files. Configure SPA fallback only for client routes so /api errors stay JSON. Apply versioned Flyway migrations on release, run the seed explicitly, then smoke-test the deployed URL through login, search, edit, history and report. Keep the data volume across app restarts. Record the URL, private credential delivery method, local startup and test commands, and video link in the submission README. Record observed timings on the 10,000-row demo with environment and query plan if a list or report feels slow.

## 8. Acceptance and verification matrix

| ID | Scenario | Observable result | Test level |
|---|---|---|---|
| T1 | Validate “720000.00”, “0”, “-1”, “1.001”, overflow, blank reason, and unchanged amount | Only the positive in-range changed amount with a reason can revise salary | Plain JUnit, fixed clock |
| T2 | Register two employees with the same normalized code | Exactly one employee and one opening event, second caller gets 409 | SQLite integration |
| T3 | Two independent transactions revise the same version | One success, one conflict, version increments once, history matches the winner | SQLite integration with synchronized start |
| T4 | Cause history insert to fail during a valid revision | Amount, version and history all retain their previous committed state | Transaction integration with controlled failing adapter |
| T5 | Query INR 720000.00 and 900000.00 plus USD 100000.00; revise one employee multiple times | INR report matches example; distinct USD row; each employee counted once | Reporting integration |
| T6 | Two employees earn 10.00 and 10.01 in one currency | Total 20.01 and average 10.01; a filter with no matches returns groups=[] | Reporting integration |
| T7 | Search duplicate names, combine filters, navigate pages; search literal % | Stable ordering, no repeated rows on an unchanged dataset, literal matching | API integration |
| T8 | Use an expired token, a token without HR scope, or no token | 401, 403 and 401 respectively. Data stays unchanged | Spring Security integration |
| T9 | Slow search response arrives late; conflict during form submission | Latest search stays visible; draft retained and current value displayed | Angular component + mocked HTTP |
| T10 | Seed twice, revise a seeded employee between runs | Still 10,000 seeded employees, preserved revision, no duplicated opening rows | Seed integration |
| T11 | Login → find employee → revise → history → filtered pay report → reload | New salary persists; total changes by exactly the delta and count stays constant | Browser smoke test on synthetic data |

Keep most domain tests free of Spring and the database. Use real temporary SQLite files and the pinned JDBC driver to test constraints, exact money handling and races. The test run should control time, fixtures and ordering. Add a standalone use-case test for stale version precedence, another for missing employee and one for registration with its opening event.

## 9. Build handoff for a smaller model

Give the model the approved requirements, this design and **one row at a time**. Each row ends at a verifiable checkpoint. The candidate reviews the diff and actual test output before the next row. Commit each completed slice when it genuinely works so the history captures how the design evolved.

| Phase | Model task and dependencies | Acceptance evidence |
|---|---|---|
| 0 · Scope | Record recruiter answers, accepted exclusions, examples and open points. Commit the one-page requirements before writing code. | Candidate-approved requirements and revised decisions. |
| 1 · Foundation | Scaffold Maven, Angular and SQLite. Configure migrations, same-origin login, session endpoint, empty directory route and test runners. | Reproducible local startup, authenticated API call and passing access tests. |
| 2 · Directory | Build catalogs, employee/history schema, registration, detail and paged search end to end. Add the repeatable seed. | Open employee detail from directory, register another, run T2, T7 and T10. |
| 3 · Salary revision | Implement domain value, transaction, history API and detail form. | T1, T3, T4, T8 and conflict portion of T9. Demonstrate stale update from two tabs. |
| 4 · Pay questions | Implement filtered aggregate query, report contract and Angular table. Finish loading, empty, error and accessibility states. | T5, T6 and remaining T9. Check an INR and a USD employee together. |
| 5 · Readiness | Package, deploy, run seed, exercise T11, document setup and record the demo. | Live URL tested after restart, test results, incremental Git log, demo link and AI usage notes. |

**Reusable model prompt**

> Work on phase [number] only. Read the approved requirements, the relevant design sections and the current repository. Identify the acceptance IDs for this phase. If a missing business decision changes stored data or an API contract, surface that question before coding. Implement the smallest end-to-end change that satisfies this phase. Use the specified money types and transaction semantics. Run the relevant tests. Report the files changed, commands run and results, unresolved issues and any deviation that needs my review. Describe a test as passing only after running it.

**AI usage record.** For each meaningful AI-assisted decision capture the goal, a representative prompt, what the model proposed, what the candidate accepted or corrected, and the test or inspection that justified it. Keep actual evidence as work proceeds. A useful review exercise is to ask the model to predict what happens if two HR tabs save different salaries simultaneously, then compare its answer with T3.

**Demo narrative.** Show the HR problem, the populated directory, a real salary edit, its history entry, and the corresponding change in a filtered report. Show why currencies are reported separately. Close with one design trade-off, one meaningful test and one concrete example of an AI suggestion that you verified or changed.

## Employee profile editing

The employee detail page links to a guarded `/employees/:id/edit` route with a typed reactive form for name, country and department. Code and currency remain read-only. Registration and editing share display-name and required-catalog validators on the frontend, and share domain display-name validation on the backend.

`EditEmployee` loads a managed JPA entity inside one transaction, checks the expected record version, validates the editable fields and flushes dirty checking. Only optimistic-lock failures naming the target employee become STALE_VERSION. No-op edits preserve version and time. Other database failures retain the sanitized server-error path and roll back the complete profile update.

One @Version protects both profile and salary updates. Profile saves create no salary event, so salary-history versions may skip profile-only record versions. Existing opening history stays at version 1, later pay changes use the next employee version, and history totals count actual events. Separate profile auditing and currency/employee-code changes are outside this increment.

The UI keeps drafts on validation, conflict and ambiguous transport failures. Conflict or uncertain completion blocks another save until HR fetches and reviews current server state. HR can keep the draft with the latest version or discard it. Successful saves invalidate the directory and return to refreshed detail. Existing unsaved-change protection applies to the edit route and to leaving a salary draft to edit the profile.
