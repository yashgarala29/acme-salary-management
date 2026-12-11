# ACME salary management backend

Use JDK 20. From this directory, run the tests and package the application.

```powershell
.\mvnw.cmd verify
```

## Local HR login

Start the local demo from this directory.

```powershell
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=demo'
```

The usernames `hr1`, `hr2`, and `hr3` share the local demo password `Abc@123`.

Import these requests separately into Postman. Copy `accessToken` from the login response into the second request.

```bash
curl 'http://127.0.0.1:8080/api/v1/auth/login' \
  --header 'Content-Type: application/json' \
  --data '{"username":"hr1","password":"Abc@123"}'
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

Expect status `UP`. On macOS or Linux, use `./mvnw verify`.

The app binds to loopback. Flyway creates `app_user` and seeds three bcrypt hashes from `R__seed_demo_hr_accounts.sql` on startup. The demo profile uses `salary-management-demo.db`.

Spring Data JPA derives the account lookup from `AppUserRepository.findByUsername`. SQLite's case-insensitive unique username column lets HR sign in with any letter case. Flyway manages the schema and Hibernate uses the SQLite community dialect to run queries.

The default profile uses `salary-management.db`. Set `ACME_DB_PATH` to use another file in an existing writable directory. Verification uses a separate temporary SQLite file.

## API authentication and deployment

- A valid Bearer token lets `GET /api/v1/session` return the signed-in HR username as `actor`. Missing or invalid tokens receive HTTP `401`.
- To sign out, send `POST /api/v1/auth/logout` with the current Bearer token. After HTTP 204, discard the token. Subsequent requests with any copy receive HTTP 401.
- The single-instance server tracks revoked token IDs in memory. Tokens expire after 15 minutes. Restarting the process rotates the signing key and invalidates all issued tokens.
- Before exposing the app beyond loopback, replace the demo accounts with deployment-specific HR accounts and use HTTPS.

See the [development plan](../docs/development-plan.md) for the remaining backend slices and product questions.
