# ACME Pay Frontend (`acme-salary-frontend`)

Standalone Angular 21 application for ACME’s HR compensation workspace, managing 10,000+ employee salaries, optimistic salary revisions, append-only audit logs, and currency-separated pay summaries against the Spring Boot REST API.

## Technology choices & prerequisites

- **Angular:** `21.2.x` (`@angular/core`, `@angular/router`, `@angular/common`, `@angular/forms`) — standalone components, `OnPush` change detection, lazy-loaded routes (`loadComponent`), built without SSR (`ssr: false`).
- **UI & Accessibility:** Angular Material `21.2.x` & Angular CDK `21.2.x` configured with Material 3 (`mat.theme` / `mat.theme-overrides`) and a light enterprise palette (`#4F46E5` primary, `#F8FAFC` page canvas, `#FFFFFF` card surface, `#0F172A` primary text). Local inline SVGs avoid external icon font dependencies.
- **TypeScript:** `~5.9.2` with `strict`, `strictTemplates`, `strictInjectionParameters`, `strictInputAccessModifiers`, `noImplicitOverride`, and `noPropertyAccessFromIndexSignature`.
- **Unit & Component Tests:** Vitest `^4.0.8` + `jsdom` via `@angular/build:unit-test` (`ng test`).
- **End-to-End Tests:** Playwright `@playwright/test ^1.66.0` running Chrome headless against the compiled Angular bundle and isolated temporary Spring Boot + SQLite instances.
- **Code quality:** ESLint `^10.3.0` + `angular-eslint` `21.4.0` + `typescript-eslint` + Prettier `^3.8.1`.
- **Supported Node.js:** `^20.19.0 || ^22.12.0 || >=24.0.0` (verified on Node `v22.13.0` and npm `11.17.0`). *(If an older global `@angular/cli` such as `16.x` is installed on `PATH`, run via npm scripts or `npx ng` inside `frontend/` so the local Angular 21 CLI is used.)*

## Installation & local startup (Windows PowerShell)

1. Install locked dependencies from `frontend/`:

   ```powershell
   npm ci
   ```

2. Start the Spring Boot backend on loopback port `8080` from `../backend/` (with explicit demo accounts or configured reviewer credentials):

   ```powershell
   cd ..\backend
   .\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=demo'
   ```

3. Start the Angular development server (`http://localhost:4200`) from `frontend/` with [proxy.conf.json](proxy.conf.json) enabled automatically via [angular.json](angular.json):

   ```powershell
   cd ..\frontend
   npm start
   ```

- **Proxy configuration (`127.0.0.1` vs `localhost`):** On Node `v22.13.0` + Windows, `localhost` resolves to IPv6 `::1`, whereas Spring Boot binds `server.address=127.0.0.1`. `proxy.conf.json` intentionally targets `http://127.0.0.1:8080` for `/api` and `/actuator` so dev requests reliably reach Spring Boot.
- **Same-origin API configuration:** All feature clients use the relative `API_BASE_URL` token (`'/api/v1'`). When deploying built static assets (`dist/acme-salary-frontend/browser/`) behind Spring Boot or a reverse proxy, configure SPA client-route fallback only for non-`/api` / non-`/actuator` paths so API errors stay JSON.

## Build, test, lint, formatting, and E2E commands

```powershell
# Production bundle (outputs to dist/acme-salary-frontend/browser/)
npm run build

# Watch-mode Vitest unit tests
npm test

# Single-run non-watch Vitest execution (CI / verification)
npm run test:ci

# ESLint (TypeScript + Angular HTML template accessibility checks)
npm run lint

# Prettier verification & auto-formatting
npm run format:check
npm run format

# End-to-end Playwright suite (requires `npm run build` + `..\mvnw.cmd package` first;
# launches isolated temporary SQLite databases and ephemeral ports automatically)
npm run e2e
```

## Folder structure

```text
frontend/
  e2e/
    helpers/           # Isolated Spring Boot JAR + temp SQLite + SPA/proxy server harness
    demo-10k-and-conflict.spec.ts
    worked-example.spec.ts
  src/
    app/
      core/
        auth/          # In-memory AuthStore, same-origin Bearer interceptor, auth/guest/root guards
        catalog/       # Session-scoped GET /catalogs cache (CatalogStore)
        config/        # Relative API_BASE_URL injection token and URL builder
        http/          # Typed ApiError, HTTP error classifier, Retry-After parser, PageResponse
        navigation/    # Unsaved-changes CanDeactivate guard using MatDialog
      features/
        auth/
          models/      # LoginRequest, LoginResponse, SessionResponse
          pages/login/ # HR sign-in form with 72 UTF-8 byte validation and live 429 countdown
        employees/
          components/
            salary-revision-panel/  # Inline optimistic-version revision editor & 409 review UI
            salary-history-section/ # Paginated UTC audit trail with independent retry
          models/      # Catalog, Employee, SalaryChange, search, and request DTOs
          pages/
            employee-directory/     # Server-paged 10k searchable directory with currency-gated bounds
            employee-register/      # Employee registration + 409 duplicate & ambiguous failure lookup
            employee-detail/        # Detail view hosting revision panel & audit log
          services/    # EmployeeApiService, in-memory DirectoryStateService
        reports/
          models/      # PaySummaryGroup, PaySummaryQuery, PaySummaryResponse
          pages/pay-summary/        # Per-currency pay report with directory scope drill-down
          services/    # ReportApiService
      layout/
        access-denied/ # 403 Forbidden recovery route
        app-shell/     # Top bar navigation, skip link, account identity, mobile drawer, sign-out
        confirm-leave-dialog/
        not-found/     # Fallback ** 404 route
      shared/
        date/          # Explicit UTC timestamp formatter
        money/         # Exact string & BigInt scale-2 decimal comparison, validation, and formatting
        pipes/         # DecimalMoneyPipe for arbitrary-length monetary totals
    styles/
      _variables.scss  # Color, spacing, radius, and focus CSS custom properties
      _typography.scss # System font stacks and .tabular-nums helper
      _theme.scss      # Angular Material M3 palette overrides & shared dense table/alert utilities
```

## Architecture, security, and state management decisions

- **In-memory authentication (`AuthStore` trade-off):** JWT bearer tokens and authenticated actor state stay strictly in memory (`signal`) and are never written to `localStorage`, `sessionStorage`, cookies, or URLs. Session establishment fetches `GET /api/v1/session` after `POST /api/v1/auth/login` before rendering HR data, tracks a `sessionEpoch` to discard stale in-flight responses after logout/expiry, and schedules an automatic client expiry timer matching `expiresIn`. **Trade-off:** A hard browser reload (`F5`) clears the in-memory session and requires signing in again.
- **Same-origin Bearer scoping:** `authInterceptor` attaches `Authorization: Bearer ...` only to exact same-origin `/api/v1/**` requests (excluding `/api/v1/auth/login`) and never leaks credentials to external or protocol-relative origins.
- **Exact decimal & `BigInt` money handling:** All individual salaries, signed revision deltas, and multi-billion report totals remain canonical strings from HTTP payloads through reactive controls (`salaryAmountValidator`) to display (`DecimalMoneyPipe`). Arithmetic comparisons and live revision previews use `BigInt` minor units (`100n`)—never IEEE-754 `Number`, `parseFloat`, `valueAsNumber`, or Angular `CurrencyPipe`.
- **Sensitive vs. URL directory state:** `DirectoryStateService` keeps search text (`q`) and salary bounds (`minSalary`, `maxSalary`) strictly in memory while syncing non-sensitive filter codes, sorting, and pagination (`country`, `department`, `currency`, `page`, `size`, `sort`, `direction`) via validated query parameters so browser Back and bookmarking preserve public navigation state without exposing pay queries in browser history.
- **Signals + RxJS without NgRx:** Local view/form state uses Angular Signals (`signal`, `computed`), while HTTP calls, 300 ms search debouncing, stale-read cancellation (`switchMap`), and retry flows use RxJS cleanly without global store boilerplate.

## 2-minute reviewer walkthrough

1. **Sign in (`/login`):** Open `http://localhost:4200` (unauthenticated requests to `/reports` preserve `?returnUrl=%2Freports`). Enter reviewer or demo HR credentials; confirm wrong credentials show generic `401` feedback and throttling shows a live countdown on `429`.
2. **Search 10,000 employees (`/employees`):** Verify `"1–25 of 10,000 employees"` and selectable page sizes (`10`, `25`, `50`, `100`), search literal text (including `%`), combine Country + Department filters, select a Currency to unlock `Min pay` / `Max pay` bounds and `Annual base pay` sorting, clear Currency to confirm dependent bounds/sort reset automatically, open a record via name link or `View details`, and press browser Back to see filters restored.
3. **Register & revise (`/employees/new` -> `/employees/:id`):** Register an employee with an independent Country and Currency; observe immediate navigation to detail view and the `"Starting salary"` row (`—` prior/change fields). Open **Revise salary**, inspect the live exact delta preview, save with a reason, and confirm the new `v2` pay, `+20.00%` / `+delta` entry, and explicit `UTC` timestamp.
4. **Concurrent conflict recovery:** In two browser tabs/contexts on the same employee, save in Tab A first, then submit Tab B at the stale version (`expectedVersion`); verify Tab B retains its draft, shows `Original` vs `Latest` vs `Proposed`, and locks submission until you click **Adopt latest version & review**.
5. **Currency-isolated pay summary (`/reports`):** Verify each currency appears on its own row (`Total`, `Minimum`, `Average`, `Maximum`) alongside represented-currency counts and headcount share bars without cross-currency mixing, click **View employees** on a currency row to jump to the scoped directory cleanly, and click **Sign out** to revoke the server token and clear local state.

## Edit employee profiles

Open an employee detail page and select **Edit employee**. The protected edit route supports full name, country and department using authoritative catalog options. Employee code and pay currency remain read-only, and salary changes use the existing revision workflow.

Saving sends a PUT to `/api/v1/employees/{id}/profile` with the version loaded when editing began. Conflicts keep the draft visible and require explicit review of current server fields before retrying with the latest version. Network/server failures also require reconciliation because a response can be lost after a successful save. Cancel and route navigation use the existing unsaved-change confirmation.

Successful saves refresh employee detail and mark the directory stale. Profile and pay saves share one record version, while salary history records only pay changes and may have nonconsecutive version numbers. The responsive form supports keyboard-accessible Material inputs, loading/retry states, catalog errors and server field errors.
