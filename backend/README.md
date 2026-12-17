# ACME salary management backend

Use JDK 20. From this directory, run the tests and package the application.

```powershell
.\mvnw.cmd verify
```

## Account provisioning and local HR login

Demo accounts (`hr1`, `hr2`, `hr3`) are provisioned by demo-profile account setup or by the employee seed. With both demo account provisioning and employee seeding disabled, default startup creates no demo accounts. Production-like profiles reject demo-account mode and skip automatic employee seeding. Flyway keeps `V1`, `V2`, and `V3` schema migrations intact and retains `R__seed_demo_hr_accounts.sql` as a no-op script (`SELECT 1;`) so existing databases validate cleanly on upgrade.

Start the local demo from this directory:

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=demo'
```

In `demo` profile (`application-demo.properties` sets `acme.security.demo-accounts.enabled=true`), `AppUserProvisioner` creates local `hr1`, `hr2`, and `hr3` demonstration accounts using synthetic BCrypt hashes only if missing (`ON CONFLICT DO NOTHING`), and refuses to activate alongside `prod`, `production`, `staging`, or `live` profiles.

For deployment or reviewer evaluation without demo accounts, start normally (or with `--spring.profiles.active=prod`) and provide externalized reviewer credentials via environment variables (never commit real secrets or passwords):

```powershell
# Generate a 60-character BCrypt hash externally and supply via environment variables:
$env:ACME_SECURITY_REVIEWER_USERNAME = "reviewer"
$env:ACME_SECURITY_REVIEWER_PASSWORD_HASH = "<bcrypt-60-char-hash>"
java -jar target/salary-management-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

- **Migrating existing databases**: When upgrading a database where the legacy `R__seed_demo_hr_accounts.sql` already ran, starting in non-demo mode keeps existing `flyway_schema_history`, preserves rotated passwords, preserves manually created users and `salary_change.changed_by` audit records, and retires only unrotated accounts whose `(username, password_hash)` still match the legacy demo hashes. Restarting never overwrites manually updated passwords in `app_user`.

Import these requests separately into Postman (for local `demo` profile). Copy `accessToken` from the login response into the second request.

```bash
curl 'http://127.0.0.1:8080/api/v1/auth/login' \
  --header 'Content-Type: application/json' \
  --data '{"username":"<username>","password":"<password>"}'
```

```bash
curl 'http://127.0.0.1:8080/api/v1/session' \
  --header 'Authorization: Bearer PASTE_ACCESS_TOKEN_HERE'
```

```bash
curl --request POST 'http://127.0.0.1:8080/api/v1/auth/logout' \
  --header 'Authorization: Bearer PASTE_ACCESS_TOKEN_HERE'
```

From a second terminal, check that the application is serving requests.

```powershell
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
```

Expect status `UP`. On macOS or Linux, use `sh ./mvnw verify`.

The app binds to loopback. A fresh default database starts with an empty `app_user` table unless `acme.security.demo-accounts.enabled=true` or both `acme.security.reviewer.username` and `acme.security.reviewer.password-hash` are supplied. The demo profile uses `salary-management-demo.db`.

Spring Data JPA derives the account lookup from `AppUserRepository.findByUsername` and department validation from `DepartmentRepository.existsByCode`. SQLite's case-insensitive unique username column lets HR sign in with any letter case. Department codes are matched exactly. Employee and salary operations use Spring JDBC on the same datasource. Flyway manages the schema and Hibernate uses the SQLite community dialect.

The default profile uses `salary-management.db`. Set `ACME_DB_PATH` to use another file in an existing writable directory. Verification uses separate temporary SQLite files.

## API authentication and deployment

- **Login validation (`POST /api/v1/auth/login`)**: Requires `Content-Type: application/json`, non-blank username (`1`–`64` trimmed characters matching `[a-zA-Z0-9._-]`), and non-empty password (`1`–`72` UTF-8 bytes without NUL bytes, preserving surrounding whitespace without silent truncation). Malformed JSON or field constraint violations return HTTP `400` (`VALIDATION`); unsupported content types return HTTP `415` (`REQUEST_ERROR`); unknown usernames and wrong passwords return the same generic HTTP `401` (`UNAUTHENTICATED`). Authentication backend faults never masquerade as `401` and return sanitized HTTP `503` (`SERVICE_UNAVAILABLE` for transient unavailability) or HTTP `500` (`INTERNAL_ERROR`).
- **JWT configuration (`JwtProperties`)**: Controlled consistently across issuance, validation, and route authorization via `acme.security.jwt.issuer` (`ACME_SECURITY_JWT_ISSUER`, default `acme-salary`), `acme.security.jwt.token-lifetime` (`ACME_SECURITY_JWT_TOKEN_LIFETIME`, default `15m`), and `acme.security.jwt.required-scope` (`ACME_SECURITY_JWT_REQUIRED_SCOPE`, default `hr`; surrounding whitespace trimmed, blank falls back to `hr`).
- **Login throttling (`LoginAttemptLimiter`)**: Controlled via `acme.security.login-throttle.enabled` (`true`), `max-attempts` (`5`), `window` (`60s`), `lock-duration` (`60s`), `client-max-attempts` (`25`), `account-max-attempts` (`15`), and `max-tracked-entries` (`10000`). Enforced across `(clientAddress, lowercaseUsername)`, client IP, and username buckets using `HttpServletRequest.getRemoteAddr()` (ignoring untrusted `X-Forwarded-For` / `Forwarded` headers) and the shared UTC `Clock`. Throttled requests return HTTP `429` (`TOO_MANY_REQUESTS`) with integer `Retry-After` seconds and `Cache-Control: no-store`.
- **Standard API errors (`ApiError`)**: `400 VALIDATION` (field/JSON bounds), `401 UNAUTHENTICATED`, `403 FORBIDDEN`, `404 EMPLOYEE_NOT_FOUND` / `REQUEST_ERROR`, `405` / `415 REQUEST_ERROR`, `409 DUPLICATE_EMPLOYEE_CODE` / `STALE_VERSION`, `429 TOO_MANY_REQUESTS`, `500 INTERNAL_ERROR`, `503 SERVICE_UNAVAILABLE`.
- A valid Bearer token lets `GET /api/v1/session` return the signed-in HR username as `actor`. Missing, invalid, expired, or revoked tokens receive HTTP `401`; tokens missing the required scope receive HTTP `403` (`FORBIDDEN`).
- To sign out, send `POST /api/v1/auth/logout` with the current Bearer token. After HTTP 204, discard the token. Subsequent requests with any copy receive HTTP 401.
- **Single-instance limitations**: Ephemeral HS256 signing keys, in-memory token revocations (`InMemoryTokenRevocationStore`), and bounded in-memory login throttle buckets (`LoginAttemptLimiter`) are process-local. Multi-instance horizontal scaling would require externalized signing keys plus a shared store (e.g., Redis) for revocations and rate limiting.
- Before exposing the app beyond loopback, ensure `demo` profile is disabled (`acme.security.demo-accounts.enabled=false`), provision an external reviewer account (`ACME_SECURITY_REVIEWER_USERNAME` and `ACME_SECURITY_REVIEWER_PASSWORD_HASH`), and terminate HTTPS in front of the service.

## Register and retrieve an employee

Use an HR bearer token from the login request above.

```bash
curl 'http://127.0.0.1:8080/api/v1/employees' \
  --header 'Authorization: Bearer PASTE_ACCESS_TOKEN_HERE' \
  --header 'Content-Type: application/json' \
  --data '{"employeeCode":"emp-00001","displayName":"Yash Garala","country":"IN","department":"ENG","currency":"INR","annualAmount":"1200000.00"}'
```

The API returns HTTP 201, the employee at version 1, and a relative `Location` header. Send a GET to that location with the same authorization header. Employee codes are trimmed and uppercased. Countries are IN, US, and GB. Currencies are INR, USD, and GBP, independently of country. Departments are ENG, OPS, and SALES.

Send annual pay as a positive decimal string with up to 14 integer digits and two fractional digits. The response always uses two fractional digits. Java converts the amount exactly with `BigDecimal`. SQLite stores INTEGER minor units, so values such as GBP 100.01 round-trip as exactly 10001 minor units.

Employee creation and its opening salary history entry commit in one transaction so an employee never starts without a salary audit record. The entry records the authenticated HR username, the reason “Starting salary,” and the employee's UTC creation timestamp. A duplicate normalized code returns 409 even when requests arrive concurrently.

## Revise an employee's annual salary

`POST /api/v1/employees/{id}/salary-revisions` requires an HR bearer token. Read the employee details first and submit the version from that response as `expectedVersion`.

```json
{
  "annualAmount": "720000.00",
  "reason": "Annual performance review",
  "expectedVersion": 1
}
```

For an employee who earned INR 600000.00, a successful response is HTTP 200 with the updated employee.

```json
{
  "id": "f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e",
  "employeeCode": "EMP-00001",
  "displayName": "Yash Garala",
  "country": "IN",
  "department": "ENG",
  "currency": "INR",
  "annualAmount": "720000.00",
  "version": 2,
  "createdAt": "2026-12-15T12:00:00Z",
  "updatedAt": "2026-12-15T12:15:00Z"
}
```

The amount must be a positive JSON decimal string with up to 14 integer digits and two fractional digits. It must differ numerically from current pay. Increases and decreases both take effect immediately in the existing currency. The reason must contain 1 to 240 characters after trimming surrounding whitespace. Send the expected version as a positive 32-bit JSON integer. Invalid fields return 400 and an unknown employee returns 404.

A stale version returns HTTP 409.

```json
{
  "code": "STALE_VERSION",
  "message": "This employee was updated by another user. Reload the latest details before saving again.",
  "fieldErrors": {}
}
```

The conditional salary update and the append-only history entry commit together. If a revision commits but its HTTP response is lost, replaying the original request returns 409. The existing salary, version, and history stay as committed. Reload the employee and have HR review the latest details before making another submission.

## Retrieve an employee's salary history

Send an HR bearer token with `GET /api/v1/employees/{id}/salary-history`. The following requests show default and explicit pagination.

```text
GET /api/v1/employees/f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e/salary-history
GET /api/v1/employees/f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e/salary-history?page=0&size=10
GET /api/v1/employees/f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e/salary-history?page=1&size=25
```

The response orders versions newest first. Page numbers start at 0, the default size is 25, and valid sizes are 1 through 100. Malformed UUIDs or invalid pagination return 400. A missing employee returns 404. A valid page past the end returns 200 with an empty `items` list and the full history totals. The totals include the opening salary, so subtract one to count revisions for an employee with history.

An employee with one revision can receive this HTTP 200 response.

```json
{
  "items": [
    {
      "version": 2,
      "previousAmount": "600000.00",
      "newAmount": "720000.00",
      "currency": "INR",
      "changeAmount": "120000.00",
      "changePercentage": "20.00",
      "changeType": "INCREASE",
      "reason": "Annual performance review",
      "changedBy": "hr2",
      "changedAt": "2026-12-15T12:15:00Z"
    },
    {
      "version": 1,
      "previousAmount": null,
      "newAmount": "600000.00",
      "currency": "INR",
      "changeAmount": null,
      "changePercentage": null,
      "changeType": "INITIAL",
      "reason": "Starting salary",
      "changedBy": "hr1",
      "changedAt": "2026-12-15T12:00:00Z"
    }
  ],
  "page": 0,
  "size": 25,
  "totalElements": 2,
  "totalPages": 1,
  "hasNext": false,
  "hasPrevious": false
}
```

`changeAmount` is the exact difference `newAmount - previousAmount`. The percentage is `(changeAmount × 100) / previousAmount`, rounded to two decimals with `HALF_UP`. Amounts and percentages are decimal strings. The change type follows the sign of the exact difference, so a small decrease can have a percentage of `"0.00"` and still be a `DECREASE`. The opening salary has type `INITIAL` and no previous amount or delta.

The count and rows in a response use one read transaction. A new revision between requests can shift rows across offset pages. Restart from page 0 to see the latest sequence.

## Search the employee directory

`GET /api/v1/employees` requires an HR bearer token. Supplied filters are combined with AND.

| Parameters | Behavior |
|---|---|
| `q` | Literal substring of employee code or display name. Surrounding whitespace is stripped, blank text is ignored, and the remaining search is limited to 100 characters. SQLite folds ASCII case and matches non-ASCII characters as written. Encode reserved URL characters, for example `q=%25` for a literal percent sign. |
| `country`, `department`, `currency` | Exact catalog codes. |
| `minSalary`, `maxSalary` | Inclusive bounds using the same decimal format and precision as registration. Provide `currency` with either bound. |
| `page`, `size` | Zero-based page, default 0. Size defaults to 25 and may be 1–100. A valid page beyond the last result returns an empty `items` array and retains the filtered totals. `hasPrevious` indicates that the requested page is above 0. |
| `sort`, `direction` | Sort by `employeeCode`, `displayName`, `country`, `department`, `annualAmount`, `createdAt`, or `updatedAt`. The default is `employeeCode ASC`. Direction accepts `ASC` or `DESC`. Ties use employee code in the same direction. Sorting by `annualAmount` requires `currency`. |

```http
GET /api/v1/employees?q=garala&page=0&size=25
GET /api/v1/employees?country=IN&department=ENG
GET /api/v1/employees?currency=INR&minSalary=500000&maxSalary=1500000&sort=annualAmount&direction=DESC
```

Example HTTP 200 body for a single matching employee.

```json
{
  "items": [{
    "id": "f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e",
    "employeeCode": "EMP-00001",
    "displayName": "Yash Garala",
    "country": "IN",
    "department": "ENG",
    "currency": "INR",
    "annualAmount": "1200000.00",
    "version": 1,
    "createdAt": "2026-12-15T12:00:00Z",
    "updatedAt": "2026-12-15T12:00:00Z"
  }],
  "page": 0,
  "size": 25,
  "totalElements": 1,
  "totalPages": 1,
  "hasNext": false,
  "hasPrevious": false
}
```

Invalid inputs return HTTP 400 with `VALIDATION` and field-specific messages. Each request uses one SQLite transaction for its count and page. A supplied department also gets a catalog check. The shared SQLite configuration begins transactions in IMMEDIATE mode, which can make concurrent directory reads and writes wait on one another. Pages from separate requests reflect the data at the time of each request, so intervening changes can shift offset-based results.

### Directory indexes

An `EXPLAIN QUERY PLAN` comparison used SQLite 3.51.3 on 10,000 in-memory synthetic rows after `ANALYZE`. The default directory uses the existing unique employee-code index. With Flyway V3, the combined country/department query uses `employee_country_department_code_idx`, and the currency/range query ordered by salary descending uses `employee_currency_salary_code_idx` without a temporary sort. Both filtered counts use covering indexes. In this fixture, country-only filtering used the country index prefix and a temporary sort for employee-code order. A leading-wildcard substring search still scans.

See the [development plan](../docs/development-plan.md) for the remaining backend slices and product questions.

## Retrieve current annual pay summaries

Send an HR bearer token with `GET /api/v1/reports/pay-summary`.

```http
GET /api/v1/reports/pay-summary
GET /api/v1/reports/pay-summary?country=IN
GET /api/v1/reports/pay-summary?department=ENG
GET /api/v1/reports/pay-summary?currency=USD
GET /api/v1/reports/pay-summary?country=IN&department=ENG&currency=INR
```

The optional country, department and currency filters combine with AND. Codes match exactly, as in the employee directory. Omit an unused filter. Empty, padded, lowercase and unknown codes return HTTP 400 with a field-specific VALIDATION error. Country and currency are independent, so a USD salary in India remains a USD salary.

The response contains only represented currencies, ordered by currency code ascending. For two matching INR employees earning 720000.00 and 900000.00, the response is HTTP 200.

```json
{
  "groups": [
    {
      "currency": "INR",
      "employeeCount": 2,
      "totalAnnualPay": "1620000.00",
      "minAnnualPay": "720000.00",
      "averageAnnualPay": "810000.00",
      "maxAnnualPay": "900000.00"
    }
  ]
}
```

Employee count is a JSON integer. All monetary fields are decimal strings with two fractional digits. Each employee is counted once using the current committed salary, regardless of how many history entries exist. Currency totals are separate. No combined monetary total or currency conversion is provided. A valid empty match returns HTTP 200 with `{"groups":[]}`.

Java accumulates totals in BigInteger minor units, allowing totals beyond SQLite's signed 64-bit integer range. Average uses exact BigDecimal division and rounds once to two decimal places with HALF_UP. Salaries 10.00 and 10.01 therefore produce total 20.01 and average 10.01. One thousand maximum salaries produce the exact total 99999999999999990.00.

Missing, invalid, expired or revoked tokens return 401. Tokens without HR scope return 403. Unexpected infrastructure failures return the existing generic 500 INTERNAL_ERROR envelope. Reports requested after a committed salary revision reflect its new amount. Failed revisions leave the prior totals intact.

The backend reads only currency and salary minor units through one JDBC callback query, plus an optional JPA department validation query. It does not load employee entities or history. The read transaction retains the existing SQLite IMMEDIATE configuration and can wait behind other transactions.

## Retrieve reference catalogs

Send an HR bearer token with `GET /api/v1/catalogs` to load all supported countries, currencies, and departments for UI forms, directory filters, and report selectors.

```bash
curl 'http://127.0.0.1:8080/api/v1/catalogs' \
  --header 'Authorization: Bearer PASTE_ACCESS_TOKEN_HERE'
```

Example HTTP 200 response:

```json
{
  "countries": [
    { "code": "GB", "label": "United Kingdom" },
    { "code": "IN", "label": "India" },
    { "code": "US", "label": "United States" }
  ],
  "currencies": [
    { "code": "GBP", "label": "British Pound" },
    { "code": "INR", "label": "Indian Rupee" },
    { "code": "USD", "label": "US Dollar" }
  ],
  "departments": [
    { "code": "ENG", "label": "Engineering" },
    { "code": "OPS", "label": "Operations" },
    { "code": "SALES", "label": "Sales" }
  ]
}
```

- Missing, invalid, expired, or revoked tokens return HTTP `401`; tokens without HR scope return HTTP `403`.
- Countries (`SupportedCountry`) and currencies (`SupportedCurrency`) are controlled three-entry domain catalogs shared with employee registration, directory search, salary validation, and pay reporting. Country and currency remain independent.
- Departments are read from the SQLite `department` table via `DepartmentRepository.findAllByOrderByCodeAsc()`, so newly inserted database departments appear automatically without code changes.
- All three lists are non-null and sorted deterministically by `code` ascending.

## Seed 10,000 demonstration employees

Starting the backend (`java -jar`, IDE launch, `.\mvnw.cmd spring-boot:run`, or `./mvnw spring-boot:run` on macOS/Linux) automatically and idempotently seeds all `10,000` demonstration employees (`DEMO-00001` through `DEMO-10000`) and their `10,000` opening salary history rows whenever `acme.seed.on-startup=true` (enabled by default in `application.properties`). Subsequent restarts against the same SQLite file skip existing demo employees (`Skipped employees: 10000`) while preserving HR salary revisions and manually registered employees.

- **Disable startup auto-seeding**: Pass `--acme.seed.on-startup=false` (or `ACME_SEED_ON_STARTUP=false` / test override in `src/test/resources/config/application.properties`) or activate any non-demo deployment profile (`prod`, `production`, `staging`, or `live`), which automatically skips startup seeding.
- **Cross-platform startup & SQLite compatibility**: SQLite native drivers (`org.xerial:sqlite-jdbc`) bundle Windows, macOS (Intel/Apple Silicon), and Linux binaries; `.gitattributes` enforces LF endings for `mvnw` and `*.sh` scripts and CRLF endings for `mvnw.cmd` and `*.ps1` scripts; `SeedEnvironmentGuard` normalizes both `\` and `/` path separators.

You can also run an explicit non-web CLI seed against `salary-management-demo.db` (or a dedicated demo file set via `ACME_DB_PATH`) without starting HTTP traffic.

From the repository root:

```powershell
# Windows (PowerShell)
.\scripts\seed-demo.ps1
.\scripts\seed-demo.ps1 -DatabasePath "C:\temp\acme-demo.db"
```

```bash
# macOS / Linux (Bash)
./scripts/seed-demo.sh
./scripts/seed-demo.sh --database-path "/tmp/acme-demo.db"
```

Or run the packaged JAR directly from `backend/`:

```powershell
# Windows
.\mvnw.cmd -q -DskipTests package
java -jar target/salary-management-0.0.1-SNAPSHOT.jar --spring.profiles.active=demo,seed --spring.main.web-application-type=none
```

```bash
# macOS / Linux
sh ./mvnw -q -DskipTests package
java -jar target/salary-management-0.0.1-SNAPSHOT.jar --spring.profiles.active=demo,seed --spring.main.web-application-type=none
```

- **Explicit `seed` CLI profile safety**: When `--spring.profiles.active=demo,seed` is active, `SeedEnvironmentGuard` requires both `demo` and `seed` profiles with `acme.seed.enabled=true` (set in `application-seed.properties`), no conflicting `prod`/`production`/`staging`/`live` profiles, and a file-backed SQLite target whose filename contains `demo` (default `salary-management-demo.db`). `SeedEnvironmentGuard` validates these rules before HikariCP or Flyway initializes, rejecting `salary-management.db` or non-demo targets with a non-zero exit code and zero writes.
- **Expected counts & distribution**: Inserts `10,000` employees (`DEMO-00001` through `DEMO-10000`, e.g., `DEMO-00001`, `DEMO-00002`, ..., `DEMO-10000`) and `10,000` opening `salary_change` rows (`version = 1`, `previous_salary_minor = NULL`, reason `Starting salary`, with synthetic HR attribution) in 500-row JDBC batches inside one SQLite `IMMEDIATE` transaction:
  - Countries & currencies: `IN` (`INR`): `5000`, `US` (`USD`): `3000`, `GB` (`GBP`): `2000`.
  - Departments: `ENG`: `5000` (`2500 IN`, `1500 US`, `1000 GB`), `OPS`: `3000` (`1500 IN`, `900 US`, `600 GB`), `SALES`: `2000` (`1000 IN`, `600 US`, `400 GB`).
- **Rerun & failure behavior**: Running startup or the CLI seed again skips all matching existing demo records (`Inserted employees: 0`, `Skipped employees: 10000`), preserving subsequent HR salary revisions and manually registered employees. Identity mismatches (same code with a different UUID, deterministic UUID assigned to another code, or a demo employee missing its `version = 1` opening history) or mid-batch database errors abort startup/execution with a non-zero exit code and roll back all changes from that run.
- **Verification**: Start the server normally (`java -jar target/salary-management-0.0.1-SNAPSHOT.jar`, `.\mvnw.cmd spring-boot:run`, or `./mvnw spring-boot:run`) and query `GET /api/v1/employees` (`totalElements: 10000`, `totalPages: 400`) and `GET /api/v1/reports/pay-summary`.

### HR accounts and seed attribution

Employee seeding executes `src/main/resources/db/seed/demo_hr_accounts.sql` inside the same transaction as employee and history writes. Both seed wrapper scripts and automatic local employee seeding use this path. It creates missing `hr1`, `hr2` and `hr3` accounts with shared local password `Abc@123`, stored as BCrypt hashes. Existing account passwords are preserved.

For the full deterministic 10,000-employee seed, opening history attribution is `hr1=9500`, `hr2=250` and `hr3=250`. Each block of 40 employee codes assigns the first 38 to hr1, the 39th to hr2 and the 40th to hr3. This spreads attribution across the country/department segments and remains stable across partial runs and reruns.

This is synthetic seed attribution only. All three HR users continue to share access to the complete directory and reports. It does not introduce employee ownership or restrict visibility.

Reruns backfill only original synthetic version-1 entries still attributed to `demo-seeder`, matching the deterministic employee's opening amount, currency, timestamp and starting-salary reason. Human-attributed opening entries, salary revisions, timestamps, amounts and current employee records are preserved. Accounts created by this SQL resource and attribution changes roll back with the employee seed if it fails. Demo-profile startup can already have provisioned accounts before the employee seed begins; those pre-existing accounts are preserved.

Inspect the opening-entry distribution with this query.

```sql
SELECT changed_by, COUNT(*) AS employee_count
FROM salary_change
WHERE version = 1
GROUP BY changed_by
ORDER BY changed_by;
```

## Edit an employee profile

Send an HR bearer token with `PUT /api/v1/employees/{id}/profile`.

```json
{
  "displayName": "Riya Sharma",
  "country": "US",
  "department": "OPS",
  "expectedVersion": 1
}
```

All three profile fields and a positive integer expectedVersion are required. The name is stripped and validated using the same 1-to-100 Unicode-character rule as registration. Country and department use exact catalog codes. Country remains independent of the existing pay currency.

A successful edit returns HTTP 200 with the complete EmployeeResponse, an updated UTC timestamp and the Hibernate-incremented record version. ID, employee code, currency, salary and creation timestamp remain unchanged. A matching unchanged normalized profile returns the current record without advancing its version or timestamp.

Profile edits and salary revisions share the employee version. A stale request returns 409 STALE_VERSION, including a concurrent profile-versus-salary change. Reload the current record and explicitly review a retained draft before resubmitting. Missing employees return 404, invalid fields/UUIDs return field-specific 400 errors, anonymous requests return 401 and non-HR callers receive 403.

Profile edits update current directory and reporting membership immediately. They do not insert a salary-history event or alter existing events. Consequently salary-history versions can have gaps. For example a profile edit can produce record version 2, followed by a salary revision at version 3, while salary history contains versions 3 and 1. History totals count actual salary events. This increment does not introduce separate profile audit history.
