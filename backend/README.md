# ACME salary management backend

Use JDK 20. From this directory, run the tests and package the application.

```powershell
.\mvnw.cmd verify
java -jar target/salary-management-0.0.1-SNAPSHOT.jar
```

From a second terminal, check that the application is serving requests.

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

Expect status `UP`. On macOS or Linux, use `./mvnw verify`.

The application opens a SQLite file named `salary-management.db` in its working directory. To use another location, set `ACME_DB_PATH` to a file path in an existing writable directory before launching the app. Flyway runs on startup. Verification uses a separate temporary SQLite file.

See the [development plan](../docs/development-plan.md) for the remaining backend slices and product questions.
