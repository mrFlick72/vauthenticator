# Tenant Setup configuration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The auth-server's Tenant Setup creates the first admin account and the management-ui client app URLs from `tenant-setup.*` configuration properties, and the vauthenticator chart sets them from values.

**Architecture:** Each job gets a small value type (`AdminAccount` for `AccountSetUpJob`, `ManagementUiUris` for `ClientApplicationSetUpJob`) passed in its constructor. `TenantSetUpProperties` (`@ConfigurationProperties("tenant-setup")`, Kotlin defaults = today's values) is converted to those values in `TenantInitConfig`; an unparseable birth date, phone or locale fails the startup. The chart renders non-empty values into the ConfigMap and the password from a Secret into an env var.

**Tech Stack:** Kotlin, Spring Boot 4.1, JUnit 5, MockK, AssertJ, Maven (`./mvnw` at repo root), Helm 3.

**Spec:** `docs/superpowers/specs/2026-12-11-tenant-setup-configuration-design.md`

## Global Constraints

- Defaults = today's values: email `admin@email.com`, password `secret!`, first name `Admin`, last name `""`, birth date/phone/locale unset; management-ui redirect `http://local.management.vauthenticator.com:8085/callback`, allowed origin `http://local.management.vauthenticator.com:8085`, post-logout `http://local.management.vauthenticator.com:8085/secure/admin/index`, logout `http://local.management.vauthenticator.com:8085/logout`.
- Property names: `tenant-setup.admin-account.{email,password,first-name,last-name,birth-date,phone,locale}`, `tenant-setup.management-ui.{redirect-uri,allowed-origin,post-logout-redirect-uri,logout-uri}`.
- Chart values: `application.tenantSetup.adminAccount.{email,firstName,lastName,birthDate,phone,locale}`, `application.tenantSetup.adminAccount.passwordSecret.{name,key}` (key default `password`), `application.tenantSetup.managementUi.{redirectUri,allowedOrigin,postLogoutRedirectUri,logoutUri}`; all other defaults `""`, not rendered when empty. Env var `TENANT_SETUP_ADMIN_ACCOUNT_PASSWORD`.
- Username is always the email. `TenantSetUpEndPoint` and the `admin` M2M client app do not change. The communication server is untouched.
- No password in chart values. Keep `values.yaml`, templates and `charts/README.md` in sync. No chart version bump, no changelog, no upgrade note.

## Review Focus

- A custom `email` with no password Secret: the account gets `secret!`. The chart README and `management.md` say so plainly, next to the Secret instructions.
- `birth-date: 11/12/1990`, `phone: 3331234567`, `locale: "%%"`: startup fails naming the property. Test in Task 3.
- A `passwordSecret.name` whose Secret or key does not exist: the pod stays in `CreateContainerConfigError`; README says to create the Secret before installing.
- A value with YAML-significant characters (`firstName: "O'Neil: ops"`, a `#` in a URL): rendered with `quote`. Checked in Task 4's `helm template` step.
- A password the policy rejects: `SignUpUse` throws at setup time, as on signup; documented in `management.md`.

---

### Task 1: `AccountSetUpJob` creates the admin account it is given

**Files:**
- Modify: `auth-server/src/main/kotlin/com/vauthenticator/server/management/init/AccountSetUpJob.kt`
- Create test: `auth-server/src/test/kotlin/com/vauthenticator/server/management/init/AccountSetUpJobTest.kt`

**Interfaces:**
- Produces: `data class AdminAccount(val email: String, val password: String, val firstName: String, val lastName: String, val birthDate: Date?, val phone: Phone?, val locale: UserLocale?)` in `AccountSetUpJob.kt`; `class AccountSetUpJob(roleRepository: RoleRepository, signUpUse: SignUpUse, adminAccount: AdminAccount)`; `execute()` unchanged.

- [ ] **Step 1: Write the failing test** `the admin account is the one given, with the email as username` (MockK relaxed `RoleRepository`, `SignUpUse`; capture the `Account` from `signUpUse.execute(ClientAppId("admin"), slot)`): given `AdminAccount("ops@acme.io", "S3cret!x", "Ops", "Team", Date.isoDateFor("1990-12-11"), Phone.phoneFor("+39 333 1234567"), UserLocale.localeFrom("it-IT"))` → `username == email == "ops@acme.io"`, other fields equal, authorities `setOf("ROLE_USER", "VAUTHENTICATOR_ADMIN")`, `emailVerified`, `NO_ACTION`; both roles saved.
- [ ] **Step 2: Run** `./mvnw test -pl auth-server -am -Dskip.npm -Dtest=AccountSetUpJobTest -Dsurefire.failIfNoSpecifiedTests=false` — expected: compile FAIL.
- [ ] **Step 3: Implement** `AdminAccount` and the constructor parameter; `TenantInitConfig` temporarily passes today's values (replaced in Task 3).
- [ ] **Step 4: Run** — expected: PASS.

### Task 2: `ClientApplicationSetUpJob` uses the management-ui URLs it is given

**Files:**
- Modify: `auth-server/src/main/kotlin/com/vauthenticator/server/management/init/ClientApplicationSetUpJob.kt`
- Create test: `auth-server/src/test/kotlin/com/vauthenticator/server/management/init/ClientApplicationSetUpJobTest.kt`

**Interfaces:**
- Produces: `data class ManagementUiUris(val redirectUri: String, val allowedOrigin: String, val postLogoutRedirectUri: String, val logoutUri: String)` in `ClientApplicationSetUpJob.kt`; `class ClientApplicationSetUpJob(clientApplicationRepository, passwordEncoder, managementUiUris: ManagementUiUris)`.

- [ ] **Step 1: Write the failing test** `the management-ui client app has the URLs given and the admin app is unchanged`: `ManagementUiUris("https://ui.acme.io/callback", "https://ui.acme.io", "https://ui.acme.io/secure/admin/index", "https://ui.acme.io/logout")` → the `vauthenticator-management-ui` app has `CallbackUri`, `AllowedOrigins(setOf(AllowedOrigin(...)))`, `PostLogoutRedirectUri`, `LogoutUri` with those values; the `admin` app saved with scopes `Scopes.from(ADMIN_FULL_ACCESS)`.
- [ ] **Step 2: Run** `... -Dtest=ClientApplicationSetUpJobTest ...` — expected: compile FAIL.
- [ ] **Step 3: Implement**; `TenantInitConfig` temporarily passes today's values.
- [ ] **Step 4: Run** — expected: PASS.
- [ ] **Step 5: Commit** Tasks 1–2: `auth-server: the tenant setup jobs take the admin account and management-ui URLs`.

### Task 3: `tenant-setup` properties

**Files:**
- Create: `auth-server/src/main/kotlin/com/vauthenticator/server/management/init/TenantSetUpProperties.kt`
- Modify: `auth-server/src/main/kotlin/com/vauthenticator/server/VAuthenticatorApplication.kt` (register in `@EnableConfigurationProperties`), `auth-server/src/main/kotlin/com/vauthenticator/server/management/ManagementConfig.kt` (`TenantInitConfig` takes `TenantSetUpProperties`)
- Modify test: `auth-server/src/test/kotlin/com/vauthenticator/server/management/TenantInitConfigTest.kt` (add `@EnableConfigurationProperties(TenantSetUpProperties::class)` to the runner, e.g. via `withUserConfiguration`)
- Docs: `auth-server/docs/management.md` (Tenant Setup: property table with format and default; password policy applies; bad value fails startup), `auth-server/local/readme.md` (one line pointing to it)

**Interfaces:**
- Consumes: `AdminAccount` (Task 1), `ManagementUiUris` (Task 2).
- Produces: `@ConfigurationProperties("tenant-setup") data class TenantSetUpProperties(val adminAccount: AdminAccountProperties = AdminAccountProperties(), val managementUi: ManagementUiProperties = ManagementUiProperties())`; `AdminAccountProperties(email, password, firstName, lastName: String, birthDate, phone, locale: String?)` with `fun toAdminAccount(): AdminAccount`; `ManagementUiProperties(redirectUri, allowedOrigin, postLogoutRedirectUri, logoutUri: String)` with `fun toManagementUiUris(): ManagementUiUris`; all defaults per Global Constraints.

- [ ] **Step 1: Write the failing tests** in `TenantInitConfigTest` (capture via the relaxed `SignUpUse`'s repositories, or read the beans' values — the builder's call; assertions are what matter):
  - `with no tenant-setup properties the admin account and URLs are today's`: the account created has `admin@email.com`, `secret!`, `Admin`, `""`, nulls; the management-ui app has today's four URLs.
  - `the tenant-setup properties set the admin account and the management-ui URLs`: `withPropertyValues("tenant-setup.admin-account.email=ops@acme.io", "...password=S3cret!x", "...first-name=Ops", "...last-name=Team", "...birth-date=1990-12-11", "...phone=+39 333 1234567", "...locale=it-IT", "tenant-setup.management-ui.redirect-uri=https://ui.acme.io/callback", ...)` → matching values.
  - `an unparseable birth date, phone or locale fails the startup naming the property`: parameterized over `birth-date=11/12/1990`, `phone=3331234567`, `locale=%%` → `assertThat(context).hasFailed()` and the root cause message contains `tenant-setup.admin-account.<name>`.
- [ ] **Step 2: Run** `... -Dtest=TenantInitConfigTest ...` — expected: compile FAIL.
- [ ] **Step 3: Implement**; parse in `toAdminAccount()`, throwing `IllegalArgumentException("tenant-setup.admin-account.birth-date is not a yyyy-MM-dd date: <value>")` (and the phone/locale equivalents) when a set value parses to `null`.
- [ ] **Step 4: Run** `... -Dtest='TenantInitConfigTest,AccountSetUpJobTest,ClientApplicationSetUpJobTest,TenantSetUpEndPointTest' ...` — expected: PASS.
- [ ] **Step 5: Write the docs**; **Commit** `auth-server: the tenant setup reads the admin account and management-ui URLs from tenant-setup properties`.

### Task 4: the chart sets them

**Files:**
- Modify: `helm-charts/charts/vauthenticator/values.yaml` (`application.tenantSetup` block, each line commented with its server default; `passwordSecret.name: ""`, `key: password`)
- Modify: `helm-charts/charts/vauthenticator/templates/configmap.yaml` (a `tenant-setup:` block; each key rendered only when non-empty, `| quote`; nothing rendered when all are empty)
- Modify: `helm-charts/charts/vauthenticator/templates/deployment.yaml` (`TENANT_SETUP_ADMIN_ACCOUNT_PASSWORD` from `secretKeyRef` when `passwordSecret.name` is set)
- Modify: `helm-charts/charts/README.md` (a "Tenant Setup" subsection under "Authorization Server": values table, `kubectl create secret generic <name> --from-literal=password=...` before install, no Secret = `secret!`, the unchanged `curl` after the communication server's), `helm-charts/charts/vauthenticator/templates/NOTES.txt` (empty today: the port-forward and `curl -X POST http://localhost:8081/actuator/tenant-setup`, after the communication server's)

- [ ] **Step 1: Write** the values, templates and docs.
- [ ] **Step 2: Run** from `helm-charts`: `helm lint charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/` — expected `0 chart(s) failed`.
- [ ] **Step 3: Run** `helm template` with the same flags — expected: no `tenant-setup:` in the ConfigMap and no `TENANT_SETUP_ADMIN_ACCOUNT_PASSWORD` env.
- [ ] **Step 4: Run** `helm template` adding `--set application.tenantSetup.adminAccount.email=ops@acme.io --set-string "application.tenantSetup.adminAccount.firstName=O'Neil: ops" --set application.tenantSetup.adminAccount.passwordSecret.name=admin-password --set application.tenantSetup.managementUi.redirectUri=https://ui.acme.io/callback#x` — expected: those keys under `tenant-setup:` quoted, the YAML parses (pipe the ConfigMap's `application.yml` through `yq` or `python3 -c 'import yaml,sys; yaml.safe_load(sys.stdin)'`), and the env var with `secretKeyRef` name `admin-password`, key `password`.
- [ ] **Step 5: Commit** `helm-charts: the vauthenticator chart sets the tenant setup's admin account and management-ui URLs`.

### Task 5: full verification

- [ ] **Step 1: Run** `./mvnw test -pl auth-server -am -Dskip.npm` — expected: BUILD SUCCESS (if `DefaultPageSetUpJobTest` fails only for missing pages, rerun without `-Dskip.npm`).
