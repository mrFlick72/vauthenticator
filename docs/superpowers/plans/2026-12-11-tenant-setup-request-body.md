# Tenant Setup request body Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `POST /actuator/tenant-setup` on the auth-server takes an optional JSON body with the first admin account and the management-ui client app URLs, defaulting each left-out field to today's value.

**Architecture:** Each job gets a small value type with today's values as its `DEFAULT` (`AdminAccount` for `AccountSetUpJob`, `ManagementUiUris` for `ClientApplicationSetUpJob`). The actuator operation takes flat nullable `String` parameters (actuator binds only root JSON keys to simple-typed parameters), builds the two values, and passes them to the jobs. An unparseable birth date, phone or locale throws `InvalidEndpointRequestException`, which actuator answers with 400.

**Tech Stack:** Kotlin, Spring Boot 4.1 actuator, JUnit 5, MockK, AssertJ, Maven (`./mvnw` at repo root).

**Spec:** `docs/superpowers/specs/2026-12-11-tenant-setup-request-body-design.md`

## Global Constraints

- auth-server only, plus docs in `auth-server/docs`, `auth-server/local/readme.md`, `helm-charts/charts/README.md`, `helm-charts/charts/vauthenticator/templates/NOTES.txt`. No chart values or other templates change. The communication server is untouched.
- No body / left-out field = today's value: email `admin@email.com`, password `secret!`, first name `Admin`, last name `""`, birth date/phone/locale `null`; management-ui redirect `http://local.management.vauthenticator.com:8085/callback`, allowed origin `http://local.management.vauthenticator.com:8085`, post-logout `http://local.management.vauthenticator.com:8085/secure/admin/index`, logout `http://local.management.vauthenticator.com:8085/logout`.
- Username is always the email.
- The `admin` M2M client app is unchanged.
- Parsing uses `Date.isoDateFor` (`yyyy-MM-dd`), `Phone.phoneFor` (`"<country> <prefix> <number>"` or `"<prefix> <number>"`), `UserLocale.localeFrom` (a language tag); a given value they return `null` for is a 400, never silently dropped.
- No changelog folder in inner projects; no upgrade note needed.

## Review Focus

- A body with a custom `adminEmail` but no `adminPassword` creates that account with `secret!`: expected by the spec (field-level defaults); the docs must say so plainly. Test: `AccountSetUpJobTest` override test covers partial values.
- `adminBirthDate` in another format (`11/12/1990`) or `adminLocale: "xx-"`: 400 with a message naming the field, nothing written. Test in Task 3 asserts the exception and that no job ran.
- `adminPhone` with one token (`"3331234567"`): `Phone.phoneFor` returns `null` → 400. Test in Task 3.
- A password the password policy rejects: `SignUpUse` throws as on signup; the pages are already saved but no account, client apps or keys are. Documented in `management.md`, no new handling.
- `curl` without `Content-Type: application/json` and with a body: actuator ignores/refuses it; docs examples always set the header.

---

### Task 1: `AccountSetUpJob` creates the admin account it is given

**Files:**
- Modify: `auth-server/src/main/kotlin/com/vauthenticator/server/management/init/AccountSetUpJob.kt`
- Create test: `auth-server/src/test/kotlin/com/vauthenticator/server/management/init/AccountSetUpJobTest.kt`

**Interfaces:**
- Produces: `data class AdminAccount(val email: String, val password: String, val firstName: String, val lastName: String, val birthDate: Date?, val phone: Phone?, val locale: UserLocale?)` with `companion object { val DEFAULT: AdminAccount }` (today's values), in `AccountSetUpJob.kt`; `fun AccountSetUpJob.execute(adminAccount: AdminAccount = AdminAccount.DEFAULT)`.

- [ ] **Step 1: Write the failing tests** (MockK `RoleRepository` and `SignUpUse`, relaxed; capture the `Account` passed to `signUpUse.execute(ClientAppId("admin"), slot)`)
  - `the default admin account is today's one`: `execute()` → `username == email == "admin@email.com"`, `password == "secret!"`, `firstName == "Admin"`, `lastName == ""`, `birthDate/phone/locale == null`, authorities `setOf("ROLE_USER", "VAUTHENTICATOR_ADMIN")`, `emailVerified == true`, `mandatoryAction == NO_ACTION`; both roles saved.
  - `the admin account is the one given, with the email as username`: `execute(AdminAccount("ops@acme.io", "S3cret!x", "Ops", "Team", Date.isoDateFor("1990-12-11"), Phone.phoneFor("+39 333 1234567"), UserLocale.localeFrom("it-IT")))` → `username == "ops@acme.io"`, `email == "ops@acme.io"`, every other field equal to the given one.
- [ ] **Step 2: Run** `./mvnw test -pl auth-server -am -Dskip.npm -Dtest=AccountSetUpJobTest -Dsurefire.failIfNoSpecifiedTests=false` — expected: compile FAIL (`AdminAccount` unresolved).
- [ ] **Step 3: Implement** `AdminAccount` and the `execute(adminAccount)` parameter; build the `Account` from it (`username = email`).
- [ ] **Step 4: Run** the same command — expected: PASS.
- [ ] **Step 5: Commit** `auth-server: the tenant setup creates the admin account it is given`.

### Task 2: `ClientApplicationSetUpJob` uses the management-ui URLs it is given

**Files:**
- Modify: `auth-server/src/main/kotlin/com/vauthenticator/server/management/init/ClientApplicationSetUpJob.kt`
- Create test: `auth-server/src/test/kotlin/com/vauthenticator/server/management/init/ClientApplicationSetUpJobTest.kt`

**Interfaces:**
- Produces: `data class ManagementUiUris(val redirectUri: String, val allowedOrigin: String, val postLogoutRedirectUri: String, val logoutUri: String)` with `companion object { val DEFAULT: ManagementUiUris }` (today's values), in `ClientApplicationSetUpJob.kt`; `fun ClientApplicationSetUpJob.execute(managementUiUris: ManagementUiUris = ManagementUiUris.DEFAULT)`.

- [ ] **Step 1: Write the failing tests** (MockK `ClientApplicationRepository` and `VAuthenticatorPasswordEncoder`, relaxed; capture saved apps)
  - `the default management-ui client app has today's URLs`: `execute()` → the `vauthenticator-management-ui` app has `CallbackUri("http://local.management.vauthenticator.com:8085/callback")`, `AllowedOrigins(setOf(AllowedOrigin("http://local.management.vauthenticator.com:8085")))`, `PostLogoutRedirectUri(".../secure/admin/index")`, `LogoutUri(".../logout")`.
  - `the management-ui client app has the URLs given and the admin app is unchanged`: `execute(ManagementUiUris("https://ui.acme.io/callback", "https://ui.acme.io", "https://ui.acme.io/secure/admin/index", "https://ui.acme.io/logout"))` → those four values; the `admin` app still saved with id `admin` and scopes `Scopes.from(ADMIN_FULL_ACCESS)`.
- [ ] **Step 2: Run** `./mvnw test -pl auth-server -am -Dskip.npm -Dtest=ClientApplicationSetUpJobTest -Dsurefire.failIfNoSpecifiedTests=false` — expected: compile FAIL.
- [ ] **Step 3: Implement** `ManagementUiUris` and pass it into `managementUIDefaultClientApp(uris)`.
- [ ] **Step 4: Run** — expected: PASS.
- [ ] **Step 5: Commit** `auth-server: the tenant setup uses the management-ui URLs it is given`.

### Task 3: the endpoint reads the optional body

**Files:**
- Modify: `auth-server/src/main/kotlin/com/vauthenticator/server/management/init/TenantSetUpEndPoint.kt`
- Modify test: `auth-server/src/test/kotlin/com/vauthenticator/server/management/init/TenantSetUpEndPointTest.kt`
- Docs: `auth-server/docs/management.md` (Tenant Setup section: the body table with each field, its format and default; a `curl -X POST -H 'Content-Type: application/json' -d '{...}'` example; a left-out field takes the default, including the password; a policy-rejected password fails the setup), `auth-server/local/readme.md` (one line: the defaults can be overridden with a body, see `docs/management.md`)

**Interfaces:**
- Consumes: `AdminAccount`, `AccountSetUpJob.execute(AdminAccount)` (Task 1); `ManagementUiUris`, `ClientApplicationSetUpJob.execute(ManagementUiUris)` (Task 2).
- Produces: `@WriteOperation fun tenantInit(adminEmail: String? = null, adminPassword: String? = null, adminFirstName: String? = null, adminLastName: String? = null, adminBirthDate: String? = null, adminPhone: String? = null, adminLocale: String? = null, managementUiRedirectUri: String? = null, managementUiAllowedOrigin: String? = null, managementUiPostLogoutRedirectUri: String? = null, managementUiLogoutUri: String? = null): ResponseEntity<Unit>` — these names are the JSON keys.

- [ ] **Step 1: Write the failing tests** (keep the existing order test, now `verify { accountSetUpJob.execute(AdminAccount.DEFAULT); clientApplicationSetUpJob.execute(ManagementUiUris.DEFAULT) }`)
  - `the body sets the admin account and the management-ui URLs`: all eleven given → jobs called with the matching `AdminAccount` (dates/phones/locales parsed) and `ManagementUiUris`.
  - `a field left out takes its default`: only `adminEmail = "ops@acme.io"` → `AdminAccount.DEFAULT.copy(email = "ops@acme.io")`, `ManagementUiUris.DEFAULT`.
  - `an unparseable birth date, phone or locale is a bad request and sets up nothing`: parameterized over `adminBirthDate = "11/12/1990"`, `adminPhone = "3331234567"`, `adminLocale = "%%"` → `assertThrows<InvalidEndpointRequestException>`, message names the parameter; `verify(exactly = 0)` on all four jobs.
- [ ] **Step 2: Run** `./mvnw test -pl auth-server -am -Dskip.npm -Dtest=TenantSetUpEndPointTest -Dsurefire.failIfNoSpecifiedTests=false` — expected: compile FAIL.
- [ ] **Step 3: Implement** the parameters; parse and build both values before any job runs; invalid → `InvalidEndpointRequestException("<param> is not a valid <format>", ...)`. Keep the run order (pages, account, client apps, keys).
- [ ] **Step 4: Run** the endpoint, both job tests and `TenantInitConfigTest` — expected: PASS.
- [ ] **Step 5: Write the docs** listed above.
- [ ] **Step 6: Commit** `auth-server: the tenant setup takes the admin account and management-ui URLs in its body`.

### Task 4: Helm docs show the setup with a body

**Files:**
- Modify: `helm-charts/charts/vauthenticator/templates/NOTES.txt` (empty today): after install, on a new tenant run the communication server's Tenant Setup first, then `kubectl -n {{ .Release.Namespace }} port-forward deploy/{{ include "vauthenticator.name" . }} 8081:8081` and a `curl -X POST http://localhost:8081/actuator/tenant-setup -H 'Content-Type: application/json' -d '{"adminEmail": "...", "adminPassword": "...", "managementUiRedirectUri": "...", ...}'`; no body = the local defaults; fields in `auth-server/docs/management.md`.
- Modify: `helm-charts/charts/README.md` near the install-order paragraph (line ~130): the same example.

- [ ] **Step 1: Write** the two docs.
- [ ] **Step 2: Run** from `helm-charts`: `helm lint charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/` and `helm template vauthenticator charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/ >/dev/null` — expected: `0 chart(s) failed`, template exit 0 (run `helm dependency update charts/vauthenticator` first if dependencies are missing).
- [ ] **Step 3: Commit** `helm-charts: the notes show the tenant setup with a body`.

### Task 5: full verification

- [ ] **Step 1: Run** `./mvnw test -pl auth-server -am -Dskip.npm` — expected: BUILD SUCCESS (if `DefaultPageSetUpJobTest` fails only for missing pages, rerun without `-Dskip.npm`).
- [ ] **Step 2: Check** `e2e/run.sh` still posts with no body (unchanged) — the default path is covered by Task 3's default test.
