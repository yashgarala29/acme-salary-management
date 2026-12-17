# Development plan

Start with [the assessment requirements draft](requirements.md), then read [the implementation design](design.md). The root REQUIREMENTS.md describes the earlier directory milestone. Use these assessment drafts for the phased build and record confirmed decisions here before implementing affected features.

| Order | Commit scope | Verification |
|---|---|---|
| 1 | Backend bootstrap | Java 20 build, executable JAR and HTTP health check |
| 2 | SQLite persistence | Flyway startup on a file-backed SQLite database and database integration tests |
| 3 | HR authentication and employee directory | Stateless HS256 JWT login/session/logout (`Authorization: Bearer`), catalogs, registration with opening history, detail and paged search (superseding the initial cookie-session/CSRF milestone) |
| 4 | Salary revisions | Atomic current salary and history writes, validation, concurrent version conflicts and rollback |
| 5 | Pay summaries | Filtered aggregates, independent currency groups and the worked example |
| 6 | Demo seed | 10,000 deterministic employees, safe reruns and preservation of revisions |
| 7a | Angular foundation | Standalone Angular 21 workspace, Material M3 light theme, lazy routes, API contracts, `BigInt`/string decimal utilities, Vitest/ESLint/Prettier |
| 7b | Angular workflows | Authentication UI, in-memory session & guards, responsive shell, catalog cache, 10k directory, registration, history, 409 conflict recovery, currency reporting, Playwright E2E |
| 8 | Deployment and demo | Deployed browser smoke test, setup instructions, video and AI usage evidence |

## Product decisions pending confirmation

- Salary measure. Proposed gross annual base pay in the employee's recorded currency.
- Pay questions. Proposed headcount, total, minimum, average and maximum, with separate rows per currency and country and department filters.
- Revision timing. Proposed immediate effect, with recorded timestamp and actor. Confirm whether historical or scheduled effective dates are required.
- Confirm registration and revision scope, spreadsheet import and lifecycle expectations, and reviewer access.
