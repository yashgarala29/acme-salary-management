# Employee JPA migration

The department migration was already unstaged when this work began. Its files are preserved separately from the employee commits.

## Increment 1

EmployeeRepository now inherits employee lookups from Spring Data JPA. EmployeeEntity maps UUIDs explicitly to VARCHAR and stores timestamp strings in the existing ISO UTC representation. Domain objects continue to carry salary validation and API data.

EmployeeJdbcWrites temporarily retains only the two write operations so registration and salary revision can migrate independently. It will be removed after the third increment.

Baseline verification passed 198 tests. New compatibility tests cover existing JDBC-created records, exact maximum money values, TEXT UUIDs, nanosecond timestamps, version 7 and missing employees. Flyway remains authoritative and no schema or dependency changes are required.

Increment 1 passed clean verify with 200 tests, zero failures, errors or skips.
