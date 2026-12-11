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
