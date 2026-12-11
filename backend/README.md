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

See the [development plan](../docs/development-plan.md) for the remaining backend slices and product questions.
