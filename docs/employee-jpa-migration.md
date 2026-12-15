# Employee JPA migration

The department migration was already unstaged when this work began. Its files are preserved separately from the employee commits.

## Increment 1

EmployeeRepository now inherits employee lookups from Spring Data JPA. EmployeeEntity maps UUIDs explicitly to VARCHAR and stores timestamp strings in the existing ISO UTC representation. Domain objects continue to carry salary validation and API data.

EmployeeJdbcWrites temporarily retains only the two write operations so registration and salary revision can migrate independently. It will be removed after the third increment.

Baseline verification passed 198 tests. New compatibility tests cover existing JDBC-created records, exact maximum money values, TEXT UUIDs, nanosecond timestamps, version 7 and missing employees. Flyway remains authoritative and no schema or dependency changes are required.

Increment 1 passed clean verify with 200 tests, zero failures, errors or skips.
## Increment 2

Registration uses EntityManager.persist for assigned UUIDs and version 1, followed by flush before the JDBC opening-history insert. The database unique constraint resolves concurrent duplicate codes. Only SQLite constraint errors naming employee.employee_code are translated to the duplicate-code application error. CHECK failures, primary-key failures and busy errors remain server failures.

JPA PersistenceException is included in the existing sanitized database error handler. No employee entity merge or preliminary duplicate lookup is used.

The pending department SQL inspection test now counts department SELECTs specifically because registration also emits an employee INSERT. Its department query and covering-index assertions are retained.
The first registration verification exposed Hibernate's detached-entity detection for assigned UUIDs with an initialized version. New registration entities now carry a null version until a PrePersist callback initializes version 1 before insertion. The next run passed all database integration tests but found a unit-test reflection overload error, which was corrected. Final clean verify passed 204 tests with zero failures, errors or skips.
