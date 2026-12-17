# ACME Salary Management (`ACME Pay`)

Employee salary management system for 10,000+ employees across multiple countries and currencies, built with **Java 20 + Spring Boot 4 + SQLite** and **Angular 21 + Angular Material**.

## Architecture overview

- **Backend ([backend/](backend/)):** Spring Boot REST API (`/api/v1`) secured with stateless HS256 JWT bearer authentication (`Authorization: Bearer`), Flyway SQLite WAL/STRICT schema migrations, hybrid Spring Data JPA + Spring JDBC persistence, optimistic concurrency (`version` + `expectedVersion`), append-only `salary_change` history, exact `BigDecimal` / `BigInteger` financial arithmetic, and deterministic 10,000-employee demo seeding.
- **Frontend ([frontend/](frontend/)):** Standalone Angular `21.2.x` SPA (`OnPush`, Signals, typed Reactive Forms, RxJS `switchMap` search cancellation, Material 3 light enterprise theme), in-memory `AuthStore`, exact string/`BigInt` decimal formatting (`DecimalMoneyPipe`), 10k server-paged directory, concurrent `409 STALE_VERSION` conflict review panel, UTC audit history, and currency-separated pay summaries.

## Quick start (Windows PowerShell 5.1)

### 1. Start the Spring Boot backend (demo profile with 10,000 seeded employees)

```powershell
cd backend
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=demo'
```

The API binds to `127.0.0.1:8080`, applies Flyway migrations, seeds `DEMO-00001`..`DEMO-10000` idempotently on first boot, and exposes local demonstration credentials only under the explicit `demo` profile (see [backend/README.md](backend/README.md) for reviewer credential provisioning in non-demo/prod mode).

### 2. Start the Angular frontend

```powershell
cd frontend
npm ci
npm start
```

Open `http://localhost:4200`. [proxy.conf.json](frontend/proxy.conf.json) forwards `/api` and `/actuator` calls to `http://127.0.0.1:8080`.

## Build & verification commands

From `backend/`:

```powershell
.\mvnw.cmd clean verify
```

From `frontend/`:

```powershell
npm ci
npm run format:check
npm run lint
npm run test:ci
npm run build
npm run e2e
```

## Documentation & artifacts

- [Requirements draft](docs/requirements.md) and [initial milestone notes](REQUIREMENTS.md)
- [Implementation design & API contract](docs/design.md)
- [Phased development plan](docs/development-plan.md)
- [10,000-employee backend performance measurements](docs/performance.md)
- [AI-assisted engineering decisions & verification log](docs/ai-usage.md)
- [Backend guide](backend/README.md) · [Frontend guide](frontend/README.md) · [2-minute walkthrough](frontend/README.md#2-minute-reviewer-walkthrough)
