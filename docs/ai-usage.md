# AI usage

## Backend bootstrap

- Request to Codex. Read the requirements and design in that order, break the assessment into incremental commits, and start with the backend.
- Implementation decision. Start with a runnable Java 21 service and a real HTTP health test. The assessment drafts leave the salary measure, reporting questions, and revision timing open, so the bootstrap has no salary data model or business routes.
- Verification. Compared Git blob hashes for both copied drafts against the originals. Ran the Windows Maven wrapper on Java 21. The integration test started Spring Boot on an ephemeral port and checked that the health endpoint returned HTTP 200 with status `UP`.
