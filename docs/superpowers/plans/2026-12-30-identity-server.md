# Identity Server Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** move accounts, passwords, roles and groups out of `auth-server` into a new `identity-server`, which the authorization server asks at every login (#485).

**Architecture:** the identity server is built complete and unused beside the authorization server (PR 2-4) and made deployable (PR 5). Its clients learn to use it while still working without it (PR 6-7). The authorization server first puts its account code behind ports with no change of server (PR 7), then one cutover PR swaps the adapter and deletes the old code (PR 8).

**Tech Stack:** Kotlin 2.3, Java 25, Spring Boot 4, Spring Authorization Server 7.0.5, PostgreSQL, Redis, Kafka, ArchUnit, MockK, Playwright, Helm 3.

**Spec:** `docs/adr/0006-identity-server-owns-accounts-and-checks-passwords.md`; vocabulary in `identity-server/CONTEXT.md`.

## The PRs

| PR | Content | Project | What `main` does after it |
|---|---|---|---|
| 1 | Browser tests of the account journeys | `e2e` | unchanged, better covered |
| 2 | Identity server: accounts, roles, groups, admin API | `identity-server` | new server builds, nobody calls it |
| 3 | Identity server: passwords, locks, Tickets, lifecycle | `identity-server`, `platform` | same |
| 4 | Identity server: internal API, events, Tenant Setup | `identity-server` | same; the server is complete |
| 5 | Chart, Kafka topics and ACLs, image, local stack | `helm-charts`, CI | it can be installed, still unused |
| 6 | Communication server and management UI accept the identity server | `communication-server`, `management-ui` | both still use the authorization server by default |
| 7 | Authorization server uses accounts through ports | `auth-server` | same server, own database, code ready to switch |
| 8 | Cutover: switch, delete, data copy, docs, website | all | the identity server is required |

Order: 1 first. 2 → 3 → 4 → 5 → 6. 7 needs only 1, so it can run beside 2-6. 8 needs all of them.

**0.11 is not released between PR 6 and PR 8**, nor `main` deployed: PR 5 and 6 already ask for topics and settings the cutover explains. **From PR 2 to PR 8 account code exists twice:** a fix in `account`, `password`, `role`, `ticket` or `failedloginlock` goes to both servers in the same PR.

## Global Constraints

- Packages `com.vauthenticator.identity.{account,password,role,ticket,management,config}`; each domain has `domain`, `adapter/<technology>`, `api` where it has endpoints, and its own wiring class. No `web`.
- `domain` depends only on itself, other domains' `domain`, `java..`, `kotlin..`, `org.slf4j..`, `org.jetbrains.annotations..`, `com.vauthenticator.platform.extensions..` and `com.vauthenticator.platform.events..`. No Spring annotations; use cases have one `execute` and are created by `@Bean` functions.
- Database: `JdbcClient` with named parameters only. HTTP: `RestClient` from the injected `RestClient.Builder` only.
- Moved API endpoints keep path, JSON, status codes and scopes.
- Domain-specific exceptions, `?: throw`, never `requireNotNull`.
- A password, hash, Ticket, link, username or email is never in a URL, log line or span of a new endpoint or client. Client-controlled text is logged through `escapedForLog()`.
- Upgrade notes and changelog only in `changelog/0.11.md`; do not bump chart versions.
- Never commit `target/`, `.agents/`, `.claude/skills/` or `suggestion.md`.
- Tests of `identity-server`: `./mvnw test -pl identity-server -am` from the root, with PostgreSQL on 5432 and Redis on 6379. `-am` also runs the platform's tests, which need LocalStack on 4566; without it run `./mvnw install -pl platform/platform,platform/platform-otel-extension -am -DskipTests` once, then `./mvnw clean package -pl identity-server`.

## Design decisions this plan adds to the ADR

1. **`Account` has no password.** Today `AccountRepository.save` writes the whole row, hash included. With the hash out of the cache, saving a cached account would erase the password, so the hash gets its own port, `AccountPasswords`, and no account update touches the column. `save` becomes `update(username, change)`, which reads, changes and writes the row in one transaction. Every later task that changes an account uses it.
2. **"Not found" is a `200` with `"account": null`.** A `404` could also come from a wrong address or a proxy, and would skip a mandatory password change. The client treats every status it does not expect as an outage.
3. **Accounts are looked up with `POST` and a body**, so no email reaches access logs or spans.
4. **Internal operations live under `/internal/**`.** The chart's Ingress and HTTPRoute expose `/api` only.
5. **Names:** scope `internal:identity`, audience `vauthenticator-identity-server`, token lifetime 60 seconds.

## The internal API

All `POST`, JSON, bearer internal token. `context` is `{"ipAddress", "userAgent"?, "sessionReference"?}`.

| Path | Request | Answer |
|---|---|---|
| `/internal/password-check` | `username`, `password`, `clientAppId`?, `context` | `200 {"outcome":"PROVEN","account":{…}}` or `200 {"outcome":"REFUSED","reason":"BAD_CREDENTIALS\|LOCKED\|DISABLED\|ACCOUNT_EXPIRED\|CREDENTIALS_EXPIRED"}` |
| `/internal/account-lookup` | `username` | `200 {"account":{…}}` or `200 {"account":null}` |
| `/internal/signup` | `email`, `password`, `firstName`, `lastName`, `birthDate`?, `phone`?, `locale`?, `clientAppId`, `context` | `201` |
| `/internal/reset-password-challenge` | `email`, `context` | `204`, also for an unknown email |
| `/internal/password-reset` | `ticket`, `newPassword`, `context` | `204` |
| `/internal/email-verification` | `ticket`, `context` | `204` |
| `/internal/mandatory-password-change` | `username`, `newPassword`, `context` | `204` |

`account`: `username`, `email`, `emailVerified`, `firstName`, `lastName`, `birthDate`?, `phone`?, `locale`?, `authorities`, `groups`, `enabled`, `accountNonLocked`, `mandatoryAction`. Never the hash.

Refusals: `422 {"reason":"PASSWORD_POLICY\|ACCOUNT_EXISTS\|INVALID_TICKET\|ACCOUNT_NOT_FOUND","message":…}`. Security: `401` without a valid token, `403` with a token that is not the internal one. An unknown username answers `BAD_CREDENTIALS`.

Examples of every request and answer are in `identity-server/src/test/resources/internal-api/*.json`; the tests of both servers read them, as they do for the events.

## Review Focus

Each line is pinned by a test in the task named.

- The identity server is down while Anna has a pending forced password change: she gets "temporarily unavailable", not her app (Task 8.2).
- An app refreshes a token during an outage: `503`, not a token without groups, and the refresh token still works afterwards (Task 8.2).
- `/userinfo` during an outage: Spring turns any exception there into `400 invalid_request`; it must be `503` (Task 8.2).
- An admin saves a cached account: the password still works (Task 3.1).
- Anna verifies her email, enrolls an SMS device first, then logs in to an MFA app: her email is still among her devices (Task 7.3).

---

## PR 1: browser tests of the account journeys

Branch `485-e2e-account-journeys`. They run against today's code, and PR 8 must keep them green unchanged.

### Task 1.1: signup, verification, reset and MFA in e2e

**Files:** Create `e2e/tests/account-journeys.spec.ts`, `e2e/support/mailbox.ts`, `e2e/pages/sign-up-page.ts`, `e2e/pages/reset-password-page.ts`, `e2e/pages/mfa-page.ts`. Modify `e2e/README.md`.

**Interfaces:** Produces `mailbox.linkFor(email, kind: 'email-verify' | 'reset-password'): Promise<string>` and `mailbox.mfaCodeFor(email): Promise<string>`, built on the MailHog reader already in `e2e/support/stack.ts`.

- [ ] Write these tests, each with its own client app (scopes for signup, reset, and `mfa:always` where needed) and a unique email:
  - `a person signs up, verifies the email and logs in`: before the link the login is refused, after it the app gets a code
  - `a verified email receives the MFA code at the first login to an app that requires it`
  - `a wrong MFA code is refused and the right one is accepted`
  - `a forgotten password is reset, and only the new one works`
  - `a reset link works once`
  - `five wrong passwords lock the account, and the right one is refused while the lock lasts`
  - `a group of the account is in its access and id tokens` (userinfo carries no groups today). Set the group with SQL through `docker compose exec postgres psql`: no admin API does it (#525)
- [ ] Run `cd e2e && ./run.sh`. Expected: all pass with no change outside `e2e`. A failure is a bug of today: report it before going on.
- [ ] Commit: `e2e: cover signup, verification, reset, MFA and locks (#485)`

---

## PR 2: identity server with accounts, roles and groups

Branch `485-identity-server`. It takes the ADR, this plan and `identity-server/CONTEXT.md`. Move the edits to `auth-server/CONTEXT.md` and `CONTEXT-MAP.md` to PR 8, except the map's new Identity Server line: until then those terms are still true where they are.

### Task 2.1: project skeleton

**Files:** Create `identity-server/{pom.xml,application.Dockerfile,AGENTS.md,CLAUDE.md,README.md}`, `src/main/kotlin/com/vauthenticator/identity/IdentityServerApplication.kt`, `config/WebSecurityConfig.kt`, `src/main/resources/application.yml`, `src/test/.../HexagonalArchitectureTest.kt`, `.github/workflows/identity-server-build.yml`. Modify root `pom.xml`, `.gitignore` (`identity-server/target/`, before staging the folder), root `AGENTS.md`, `CONTEXT-MAP.md`, `.github/workflows/story-updates.yml` (add `identity-server` to both lists).

**Interfaces:** Produces artifact `vauthenticator-identity`, image `mrflick72/vauthenticator-identity-k8s`, API port 8080, properties `identity.cors.allowed-origins`, `identity.authorization-server.jwk-set-uri`. Model the pom, Dockerfile, workflow and `/api/**` security chain on `communication-server`; add JDBC, PostgreSQL and Redis, and PostgreSQL and Redis services to the workflow.

- [ ] Write `HexagonalArchitectureTest` with: `the domains depend on nothing but the domains, the language, the log and the platform's events`; `only the wiring depends on the adapters`; `the adapters do not depend on the endpoints or the wiring`; `no domain uses another domain's adapter or api`
- [ ] Write `IdentityServerStartTest.starts when the authorization server cannot be reached`: `jwk-set-uri` on a closed port, context starts, health is `UP`
- [ ] Implement, then run `./mvnw package -pl identity-server -am`. Expected: `BUILD SUCCESS`
- [ ] Commit: `Identity server: project skeleton (#485)`

### Task 2.2: roles and groups

**Files:** Create `identity-server/src/main/resources/data/schema.sql` (`ROLE`, `GROUPS`, `GROUPS_ROLE`, `ACCOUNT`, `ACCOUNT_ROLE`, `ACCOUNT_GROUP`, column for column as in `auth-server`), `role/{domain,adapter/jdbc,adapter/redis,adapter/security,api}`, `role/RoleConfig.kt`, test support `JdbcUtils`, `RedisUtils`.

**Interfaces:** Produces `RoleRepository`, `GroupRepository`, `Administration { isAdministrator(): Boolean; requireAdministrator() }`, `ApiPermissions.validate(authentication: Authentication?, scope: String): JwtAuthenticationToken` in `config`, since every domain's `api` uses it.

- [ ] Copy the tests of `RoleEndPoint`, `GroupEndPoint`, both repositories, the role cache and `SecurityContextAdministration`, with the new package names. `JdbcUtils` uses its own database, `identity_test`, so the two servers' tests never share tables
- [ ] Run them. Expected: compilation fails
- [ ] Move the code over, putting the Jackson converter of `Role.kt` in `adapter/redis`, and `ApiPermissions` (JWT only, no session) in `config`
- [ ] Run `./mvnw test -pl identity-server -am`. Expected: PASS, architecture test included
- [ ] Commit: `Identity server: roles and groups (#485)`

### Task 2.3: accounts and their admin API

**Files:** Create `account/{domain,adapter/jdbc,adapter/redis,api}`, `account/adapter/CachedAccountRepository.kt`, `account/AccountConfig.kt`, `AdministrationArchitectureTest.kt`.

**Interfaces:** Produces
- `Account` as today **without `password`**
- `AccountRepository { accountFor(username: String): Account?; update(username: String, change: (Account) -> Account): Account?; create(account: Account, passwordHash: String); findUserNamesMatching(pattern, after, size) }`
- `AccountAdministration`, `UpdateAccountAsAdmin.execute(request, clientAppId)` (today `AccountUpdateAdminAction`), `SaveAccount.execute(userName: String, account)`
- `GET /api/admin/accounts/{email}/email`, `PUT /api/admin/accounts`, `PUT /api/accounts`

- [ ] Write the new tests:
  - `JdbcAccountRepositoryTest.updating an account leaves its password hash as it is`
  - `AccountCacheContentConverterTest.the cached account has no password`: the JSON contains neither `password` nor the hash
- [ ] Bring the decorators that evict the account cache when a role or a group changes, with their tests: they need the account cache of this task
- [ ] Put `FailedLoginLockReleasedEvent` in `account/domain`, since the admin update publishes it, and a minimal `config/EventsConfig.kt` (the platform's dispatcher and logger, nothing published on a Channel until PR 4)
- [ ] Copy the existing tests of these classes, and from `AdministrationArchitectureTest` the account half and the "who decides" test
- [ ] Run, see them fail, move the code, run again. Expected: PASS
- [ ] Commit: `Identity server: accounts and their admin API (#485)`

PR lines: `Website: not needed, nothing uses the new server yet` and `Changelog: not needed, written with the cutover`.

---

## PR 3: passwords, locks, Tickets and lifecycle

Branch `485-identity-passwords`.

### Task 3.1: password storage and policy

**Files:** Create `password/domain/{AccountPasswords,PasswordPolicy,PasswordHasher}.kt`, `password/adapter/{jdbc,spring}`, `password/PasswordConfig.kt`. Modify `schema.sql` (`PASSWORD_HISTORY`).

**Interfaces:** Produces
- `AccountPasswords { hashOf(username: String): String?; change(username: String, hash: String); completeMandatoryChange(username: String, hash: String) }`. The last one sets the hash and `mandatory_action = 'NO_ACTION'` in one `UPDATE`
- `PasswordHasher { hash(password: String): String; matches(password: String, hash: String): Boolean }`, bcrypt (12) or argon2 by the same `password-encoder.implementation` property

- [ ] Write `JdbcAccountPasswordsTest`: `change replaces the hash and nothing else`; `completing a mandatory change clears the mandatory action`; `an unknown username has no hash`
- [ ] Write `CachedAccountTest.an admin save of a cached account keeps the password` (cache on, read, save, `hashOf` unchanged) and `a completed mandatory change evicts the cached account`
- [ ] Copy the policy, history and encoder tests; add `a hash written by the authorization server's encoder matches`, with one literal bcrypt and one literal argon2 hash
- [ ] Implement, with a decorator that evicts the account cache on `completeMandatoryChange`. Run. Expected: PASS
- [ ] Commit: `Identity server: password storage, policy and history (#485)`

### Task 3.2: the Password Check and the Failed-Login Lock

**Files:** Create `password/domain/CheckPassword.kt`, `password/domain/failedloginlock/*`, their adapters. Modify `platform/platform/.../events/RequestContext.kt` and its test.

**Interfaces:** Produces
- `CheckPassword.execute(username: String, password: String, clientAppId: String?): PasswordCheck`
- `sealed interface PasswordCheck { data class Proven(val account: Account); data class Refused(val reason: RefusalReason) }`
- Platform: `RequestContext.current()` returns the context set with `RequestContext.actFor(context: RequestContext)` on the current request, and the request's own otherwise

- [ ] Write `CheckPasswordTest`:
  - `the right password of an active account is proven and resets the failures`
  - `a wrong password is refused and counted`
  - `a locked account is refused, even with the right password, without counting`
  - `an expired Failed-Login Lock is lifted, then the password decides`
  - `the wrong password that reaches the threshold locks the account and publishes the lock`
  - `an unknown username is refused as bad credentials, after hashing once and counting nothing`: verify exactly one `matches` against a fixed dummy hash
  - `a disabled, an expired and a credentials-expired account are refused with their reason`. Order: locked, disabled, account expired, password, credentials expired, as Spring does today
- [ ] Write `RequestContextTest.an event says who the caller acts for`
- [ ] Copy the tests of `FailedLoginLock`, its repository and its Redis counter. The Redis keys get the prefix `identity:`
- [ ] Implement, then run `./mvnw test -pl platform/platform,identity-server,auth-server -am`. Expected: PASS
- [ ] Commit: `Identity server: the Password Check and the Failed-Login Lock (#485)`

### Task 3.3: Tickets, signup, verification, reset and change

**Files:** Create `ticket/{domain,adapter/jdbc}`, `ticket/TicketConfig.kt`, `account/domain/signup/SignUp.kt`, `account/domain/emailverification/{IssueEmailVerificationChallenge,VerifyEMail}.kt`, `password/domain/resetpassword/{IssueResetPasswordChallenge,ResetPassword}.kt`, `password/domain/changepassword/{ChangePassword,CompleteMandatoryPasswordChange}.kt`, endpoints in `account/api` and `password/api`. Modify `schema.sql` (`TICKET`: `ticket`, `ttl`, `user_name`, `client_application_id`, `purpose`).

**Interfaces:** Produces
- `Ticket(id, userName, clientAppId, expiresAt, purpose: TicketPurpose)`, `enum TicketPurpose { RESET_PASSWORD, EMAIL_VERIFICATION }`, `TicketRepository.redeem(id: TicketId, purpose: TicketPurpose): Ticket?` (atomic `DELETE … RETURNING`)
- `SignUp.execute(clientAppId: String, newAccount: NewAccount)`; `NewAccount` has the profile and the password, **no roles or groups**
- `VerifyEMail.execute(ticket)`, `ResetPassword.execute(ticket, newPassword)`, `ChangePassword.execute(username, newPassword)`, `CompleteMandatoryPasswordChange.execute(username, newPassword)`
- `POST /api/accounts` (`admin:signup`), `PUT /api/accounts/password`, `PUT /api/verify-challenge`, `PUT /api/reset-password-challenge`, all JWT only, and `PUT /api/reset-password/{ticket}`
- Property `identity.front-channel-base-url`: links are `<it>/email-verify/<ticket>` and `<it>/reset-password/<ticket>`

- [ ] Write the new tests:
  - `SignUpTest.a new account has the default role only, no group, and is locked until verified`
  - `AccountEndPointTest.roles and groups in a signup are ignored`: `201`, stored account has `ROLE_USER` only
  - `VerifyEMailTest.verifying enables and unlocks the account`; `a reset-password ticket does not verify an email`; `a ticket works once`
  - `ResetPasswordTest.a password the policy refuses leaves the ticket usable`: check the policy before redeeming
  - `CompleteMandatoryPasswordChangeTest.a refused password leaves the mandatory action`
- [ ] Copy the remaining tests of these flows, without their MFA parts
- [ ] Implement, run. Expected: PASS
- [ ] Commit: `Identity server: signup, email verification, password reset and change (#485)`

### Task 3.4: password lifecycle

**Files:** Create `password/domain/lifecycle/*`, `password/adapter/scheduling/PasswordLifeCycleJob.kt`, `password/api/PasswordLifeCycleEndPoint.kt`. Modify `schema.sql` (`PASSWORD_LIFECYCLE_RULES`), `AdministrationArchitectureTest`.

**Interfaces:** Produces the five endpoints of `auth-server/docs/password-lifecycle.md`, unchanged, and the same cron property `password.password-life-cycle.cron`.

- [ ] Copy the tests, the lifecycle half of `AdministrationArchitectureTest` included; run, see them fail
- [ ] Move the code: the `@Scheduled` trigger in the adapter, the work in a use case. Run. Expected: PASS
- [ ] Commit: `Identity server: password lifecycle (#485)`

---

## PR 4: internal API, events and Tenant Setup

Branch `485-identity-internal-api`.

### Task 4.1: the internal API and its own check

**Files:** Create `config/InternalApiSecurityConfig.kt`, `password/api/InternalPasswordEndPoint.kt`, `account/api/InternalAccountEndPoint.kt`, `src/test/resources/internal-api/*.json`.

**Interfaces:** Consumes PR 3's use cases. Produces the internal API above. Its security chain matches `/internal/**`, runs before the `/api/**` one, and accepts a JWT only if `aud` contains `vauthenticator-identity-server` **and** the `scope` claim contains `internal:identity`. It reads the claims, never `isAdministrator` or the authorities.

- [ ] Write `InternalApiSecurityTest`, running every case on every path registered under `/internal`:
  - `no token is refused` (401); `the internal token passes`
  - `an Administrator's token is refused` (403), once with `admin:full-access`, once with the Administrator Role
  - `a role named like the internal scope is refused` (403)
  - `the internal scope for another audience is refused`; `the audience without the scope is refused`
  - `an expired internal token is refused` (401)
- [ ] Write `InternalApiContractTest`: each example request gives its example answer; `no answer contains a password hash`; `an unknown username and a wrong password get the same answer`; `an unknown account is a 200 with a null account`; `the lock event names the browser's address, not the caller's`
- [ ] Implement, calling `RequestContext.actFor` with the request's `context`. Run. Expected: PASS
- [ ] Commit: `Identity server: the internal API the authorization server calls (#485)`

### Task 4.2: the events Channel

**Files:** Create `identity-server/docs/identity-server-events.md`, `config/EventsConfig.kt`, `account/adapter/messaging/ChannelPublishingEventConsumer.kt`, `src/test/resources/identity-server-events/{account-signed-up,email-verification-challenge-issued,reset-password-challenge-issued}.json`.

**Interfaces:** Produces Channel `identity-server-events` (`event.channel`) with the three types, JSON exactly as today's.

- [ ] Write `IdentityServerEventsContractTest` against the three examples, plus `a sign-up is published before its verification challenge` and `a sign-up never carries the password`
- [ ] Implement, keeping today's consumer order and today's rule that a refused publish fails the call. Run. Expected: PASS
- [ ] Commit: `Identity server: publish its events on its own Channel (#485)`

### Task 4.3: Tenant Setup and clean-up

**Files:** Create `management/{TenantSetUpEndPoint,TenantSetUpConfig,TicketCleanUpEndPoint}.kt`, `identity-server/docs/management.md`.

**Interfaces:** Produces `POST /actuator/tenant-setup` (default roles, first administrator from `tenant-setup.admin-account.*`, same keys as today) and `POST /actuator/database-clean-up` (expired Tickets), on the management port only.

- [ ] Write `TenantSetUpTest.creates the default roles and an administrator with a verified email` and `the setup alone may create an administrator`; copy the property tests
- [ ] Implement, keeping the setup's `Administration` private to its config file. Run. Expected: PASS
- [ ] Commit: `Identity server: Tenant Setup and clean-up (#485)`

---

## PR 5: make it installable

Branch `485-identity-chart`.

### Task 5.1: chart, Kafka and release

**Files:** Create `helm-charts/charts/identity-server/` (from `communication-server`'s chart). Modify `charts/vauthenticator/{values.yaml,templates/kafka-provisioning.yaml,templates/kafka-secrets.yaml}`, `helm-charts/{AGENTS.md,README.md}`, `charts/README.md`, `.github/workflows/release.yml` (version, image, chart), `.github/workflows/identity-server-build.yml` (push of the image), `changelog/0.11.md`.

**Interfaces:** Produces Service `identity-server` on port 8080; Kafka values `kafka.identityEventChannel: identity-server-events` and `kafka.users.identityServer.username: identity-server`; required chart values `application.datasource.url`, `application.authorizationServer.baseUrl`, `application.frontChannelBaseUrl`, `application.cors.allowedOrigins`.

- [ ] In `identity-server-build.yml`, push the image to Docker Hub, as the sibling workflows do
- [ ] Provision topics `identity-server-events` and `identity-server-events-dead-letter`. ACLs: the identity server writes the first; the communication server reads it and writes the dead letter
- [ ] The Ingress and HTTPRoute route `/api` only; add an optional NetworkPolicy, off by default
- [ ] Run `helm lint charts/identity-server` with the required values, and `helm template` with the Ingress and the HTTPRoute on. Expected: no failure, and `/api` is the only path in both
- [ ] Install in kind, from scratch and as an upgrade of the current chart. Expected: the generated passwords of the other Kafka users do not change, the pod is ready, and the authorization server's Kafka user cannot write `identity-server-events`
- [ ] Commit: `helm-charts: the identity server and its Kafka Channel (#485)`

### Task 5.2: local and e2e stacks

**Files:** Modify `auth-server/local/{docker-compose.yml,readme.md}`, `e2e/{docker-compose.yml,run.sh}`. Create `auth-server/local/identity-server.yml`, `e2e/identity-server/application.yml`, and an init script that creates the database `identity` and loads its schema.

- [ ] Add the server on ports 9097 (API) and 9098 (management); check first that nothing in either stack uses them. `run.sh` builds it and waits for its health, with no Tenant Setup yet
- [ ] Run `e2e/run.sh`. Expected: all green
- [ ] Commit: `e2e, local: run the identity server beside the others (#485)`

---

## PR 6: the clients accept the identity server

Branch `485-identity-clients`. Two projects in one PR because both only add an address; split it if you prefer.

### Task 6.1: communication server subscribes to both Channels

**Files:** Modify `communication-server`: `config/{EventConfig,WelcomeConfig}.kt`, `application.yml`, `CONTEXT.md`, `AGENTS.md`, `README.md`. Rename `AuthorizationServerEvent` → `PublishedEvent`, `AuthorizationServerEventListener` → `PublishedEventListener`, `JsonAuthorizationServerEventReader` → `JsonPublishedEventReader`; glossary term **Authorization Server Event** → **Published Event**.

**Interfaces:** Produces `communication.identity-event-channel` (default `identity-server-events`) and `communication.identity-server.base-url`, which defaults to `communication.authorization-server.base-url` until PR 8. The token URI does not change.

- [ ] Write `an account signing up on the identity server's Channel is sent a welcome email` with embedded Kafka and the example file of `identity-server`, and `the Welcome Resend reads the account from the identity server's address`
- [ ] Implement, run `./mvnw test -pl communication-server -am`. Expected: PASS
- [ ] Commit: `Communication server: react to the identity server's events too (#485)`

### Task 6.2: management UI address

**Files:** Modify `management-ui/src/config/ConfigLoader.ts`, `src/admin/{roles/RoleRepository,account/AccountRepository,passwordlifecycle/PasswordLifeCycleRepository}.tsx`, `docker/` (config and telemetry templates, `40-generate-app-config.sh`), the `management-ui` chart (`application.identityBaseUrl`).

**Interfaces:** Produces `getIdentityBaseUrl(): Promise<string>`, from `IDENTITY_BASE_URL`; when empty, `idpBaseUrl`. `ClientAppRepository`, `KeyRepository` and `ScopeRepository` stay on `idpBaseUrl`, `/api/password` included.

- [ ] Write the tests: `roles, accounts and lifecycle rules are asked of the identity server`; `without its address they are asked of the authorization server`; `a secret is generated by the authorization server`
- [ ] Add the address to the telemetry template too, so a trace goes on in the identity server
- [ ] Run the unit tests and `e2e/run.sh` with the address unset. Expected: all green
- [ ] Commit: `management-ui: accounts, roles and lifecycle have an address of their own (#485)`

---

## PR 7: the authorization server uses accounts through ports

Branch `485-auth-server-account-ports`. Same server and same database: this PR separates "how the code asks" from "who answers".

### Task 7.1: the ports and a local adapter

**Files:** Create in `auth-server` `account/domain/{AccountHolder,AccountHolders,PasswordChecker,AccountFlows}.kt`, `account/adapter/local/*` (deleted in PR 8), `login/IdentityAuthenticationProvider.kt`. Modify `UserInfoEnhancer`, `GroupTokenEnhancer`, `AwsLambdaFunctionContextFactory`, `ChangePasswordLoginWorkflowHandler`, `mfa/domain/*`, `WebSecurityConfig`.

**Interfaces:** Produces
- `AccountHolder`: the fields of `account` in the internal API
- `AccountHolders { find(username: String): AccountHolder? }`, `null` only when the account does not exist
- `PasswordChecker { check(username: String, password: String, clientAppId: ClientAppId?): PasswordCheck }`
- `AccountFlows { signUp(…); issueResetPasswordChallenge(email); resetPassword(ticket, newPassword); verifyEmail(ticket); completeMandatoryPasswordChange(username, newPassword) }`
- `IdentityServerUnavailableException`, for anything that is not an answer

- [ ] Write `IdentityAuthenticationProviderTest`: `a proven password gives a principal with the roles and no password`; `each refusal reason gives its Spring exception`; `an unavailable identity server is not bad credentials` (`InternalAuthenticationServiceException`)
- [ ] Write `AccountPortsArchitectureTest.only the local adapter uses the account repository`: login, mfa, oauth2, oidc, lambdas and the `web` controllers do not use `AccountRepository`
- [ ] Implement. The principal stays Spring's `User`, so sessions and stored authorizations are still readable; `SharedSessionTest` proves it. `FailedLoginLockAuthenticationListener` goes: the check counts. Login Events keep coming from Spring's events
- [ ] Run `./mvnw test -pl auth-server -am`. Expected: PASS
- [ ] Commit: `Authorization server: ask about accounts through ports (#485)`

### Task 7.2: browser flows and one mandatory change

**Files:** Modify `AccountEndPoint`, `RestPasswordEndPoint`, `MailVerificationController`, `ChangePasswordController`.

- [ ] Write `ChangePasswordControllerTest.the new password and the cleared action are one call`, `AccountEndPointTest.roles and groups in a signup are ignored`, and `a refused signup, reset or link answers as before` with today's status codes
- [ ] Implement, run the module's tests. Expected: PASS
- [ ] Commit: `Authorization server: browser flows call the account ports (#485)`

### Task 7.3: MFA associates a verified email when it needs it

**Files:** Create `mfa/domain/AssociateVerifiedEmail.kt`. Modify `MfaMethodsEnrollment`, `MfaMethodsEnrollmentAssociation`, `IssueMfaChallenge`, `OtpMfaVerifier`, `VerifyEMailChallenge`.

**Interfaces:** Produces `AssociateVerifiedEmail.execute(account: AccountHolder)`: when `emailVerified` and no associated device has the email as its channel, associates it, once, and makes it the default only if there is none.

- [ ] Write `AssociateVerifiedEmailTest`: `a verified email becomes an associated default device`; `an email not verified is left alone`; `a default device already chosen stays the default`; `two requests at once make one device`
- [ ] Write `it runs before listing, challenge, enrollment and association`, one test per use case, and `enrolling an SMS device first still leaves the email associated`
- [ ] An account holder may revoke the email device while another is associated (ADR 0009, a hard delete), so the association happens **once per account and email**. Add the table `MFA_EMAIL_ASSOCIATION (user_name, email, primary key (user_name, email))`: whoever inserts the row associates the device, in the same transaction. Test: `a revoked email device does not come back`
- [ ] Seed the table in the upgrade notes with one row for every account that has an associated device: those were already associated by their link. Test the statement on an account that revoked its email device
- [ ] The verification Ticket no longer names an MFA device. Run the module's tests and `e2e/run.sh`. Expected: all green, PR 1's journeys unchanged
- [ ] Commit: `MFA: associate a verified email when its devices are needed (#485)`

The changelog gets the signup rule, and the new table with its seed statement.

---

## PR 8: the cutover

Branch `485-cutover`. It changes several projects on purpose: the contract between them changes at once.

### Task 8.1: the internal token, and no client app with its scope

**Files:** Create in `auth-server` `account/adapter/restclient/InternalTokenFactory.kt`, `oauth2/token/InternalScopeGuard.kt`. Modify `StoreClientApplication`, `AuthorizationServerConfig`.

**Interfaces:** Produces `InternalTokenFactory.token(): String`, signed in process with a current signature key and its `kid`; claims `iss`, `aud`, `scope: ["internal:identity"]`, `iat`, `exp` (+60 s), `jti`; reused until 10 s before it expires.

- [ ] Write `InternalTokenFactoryTest` on the claims and `kid`, and `a rotated key is not used for a new token`
- [ ] Write `StoreClientApplicationTest.a client app with the internal scope is refused, even from an Administrator` (`400`)
- [ ] Write `InternalScopeGuardTest.no issued token carries the internal scope`: once from a client app row written straight to the database, once from the lambda's claims. The guard runs last in `jwtCustomizer` and fails with `invalid_scope`
- [ ] Implement, run. Expected: PASS
- [ ] Commit: `Authorization server: sign its own token for the identity server (#485)`

### Task 8.2: ask the identity server, and fail clearly when it does not answer

**Files:** Create `account/adapter/restclient/{RestClientAccountHolders,RestClientPasswordChecker,RestClientAccountFlows}.kt`, `account/adapter/RequestScopedAccountHolders.kt`, `web/IdentityServerUnavailableFilter.kt`. Modify `AuthorizationServerConfig`, `SessionSafeFailureHandler`, the login page and its messages.

**Interfaces:** Consumes the ports of Task 7.1. Produces properties `identity-server.base-url`, `identity-server.connect-timeout` (default `2s`), `identity-server.read-timeout` (default `5s`).

- [ ] Write the contract tests of the three adapters with `MockRestServiceServer` and the files in `../identity-server/src/test/resources/internal-api/`
- [ ] Write `anything that is not an answer is an outage`: 401, 403, 404, 500, timeout, refused connection and invalid JSON each throw `IdentityServerUnavailableException`, and only `{"account":null}` gives `null`. No retries: a repeated password check would count twice
- [ ] Write `RequestScopedAccountHoldersTest`: `one request asks once`; `the next request asks again`; `a change in the request is seen after it`; `a failure is not remembered`
- [ ] Write `IdentityServerOutageTest` on the running server with the identity server stubbed as down:
  - `a login says the service is unavailable, not that the password is wrong`: redirect to `/login?unavailable`, with its own message
  - `an authorization request with a pending password change gets 503, not a code`
  - `a token refresh gets 503 and works again after the outage`
  - `userinfo gets 503`: Spring's filter catches every exception, so map the cause in the userinfo endpoint's error handler
  - `client credentials still get a token`; `the server starts`
- [ ] Implement, run. Expected: PASS
- [ ] Commit: `Authorization server: ask the identity server about accounts (#485)`

### Task 8.3: delete what moved

**Files:** Delete from `auth-server` `account/adapter/{local,jdbc}`, the account cache, `password/` (except the encoder, `PasswordGenerator` and its endpoint, and the change and reset pages with their handler), `login/failedloginlock`, `role/` (except `Administration`, `PermissionValidator`, `isAdministrator` and the token enhancers), the account, role, group and lifecycle endpoints, `AccountSetUpJob`, and the three events that moved with their examples. Modify `schema.sql` (drop eight tables), `DatabaseTtlEntryCleanJob` (MFA Tickets and keys), `AdministrationArchitectureTest` (client app half), `docs/authorization-server-events.md`.

- [ ] Write `AccountsAreElsewhereTest`: no class of `auth-server` names the tables `ACCOUNT`, `ROLE`, `GROUPS`, `PASSWORD_HISTORY` or `PASSWORD_LIFECYCLE_RULES`; `POST /api/accounts` with a bearer JWT and no session client app is `403`
- [ ] Delete, run `./mvnw package`. Expected: `BUILD SUCCESS` for every module
- [ ] Commit: `Authorization server: remove what the identity server owns (#485)`

### Task 8.4: switch every address

**Files:** Modify the `vauthenticator` chart (`application.identityServer.baseUrl`, default `http://identity-server:8080`), the `management-ui` and `communication-server` charts, `communication-server/application.yml` and `ConfigLoader.ts` (remove both fallbacks: the address is required), `auth-server/local`, `e2e/{docker-compose.yml,run.sh,management-ui.env,support/admin-api.ts,support/stack.ts}`.

- [ ] Tenant setups in order: communication server, identity server, authorization server
- [ ] Add `e2e/tests/identity-server-outage.spec.ts`, running alone: with the container stopped, a login shows the unavailable message; started again, the same login works
- [ ] Run `e2e/run.sh`. Expected: all green; in `account-journeys.spec.ts` only the database of the SQL group step changes
- [ ] Commit: `Switch to the identity server in the charts, the UI and e2e (#485)`

### Task 8.5: copy the data of an existing installation

**Files:** Create `identity-server/upgrade/0.11-copy-accounts.sh`, `identity-server/upgrade/0.11-drop-old-tables.sql`, `identity-server/docs/upgrade-0.11.md`.

**Interfaces:** Produces `0.11-copy-accounts.sh <source-url> <target-url>`: loads the schema in an empty target, copies `ROLE`, `GROUPS`, `GROUPS_ROLE`, `ACCOUNT`, `ACCOUNT_ROLE`, `ACCOUNT_GROUP`, `PASSWORD_HISTORY` and `PASSWORD_LIFECYCLE_RULES` with `pg_dump --data-only --column-inserts`, then compares row counts. It refuses a target that already has accounts, changes nothing in the source and prints no row.

- [ ] Rehearse on a 0.10 database with a locked account, an account in a group, a pending mandatory change, a lifecycle rule and a used password. Expected: equal counts; all of them behave as before; a session opened before the upgrade still gets tokens
- [ ] Run it twice. Expected: the second run refuses
- [ ] Break it halfway. Expected: the target is left empty (one transaction) and the source untouched
- [ ] Write the steps: stop both servers, back up, copy, delete the Redis keys of the old account cache, start, check a login, then drop the old tables. Until the drop, going back means the old version on its own tables, losing changes made since
- [ ] Commit: `Identity server: copy the accounts of an existing installation (#485)`

### Task 8.6: documentation, website, changelog

**Files:** Modify `auth-server/{CONTEXT.md,AGENTS.md,README.md,docs/*}`, `CONTEXT-MAP.md`, root `AGENTS.md`, `website/src/pages/{architecture.md,install/*,features/*}`, `changelog/0.11.md`. Move `password-lifecycle.md` and `failed-login-lock.md` to `identity-server/docs`. The glossary split of `auth-server/CONTEXT.md` and `CONTEXT-MAP.md` is already written in commit `762c6ed58` (found among the commits of PR 2 if the PR is squash-merged): apply it again.

- [ ] Changelog upgrade notes: the identity server is required and login stops without it; the database copy; the same `password-encoder.implementation`; topics and ACLs for an external Kafka; new chart values and keys; the API addresses that move; signup ignores roles and groups; reset links to ask for again, verification links for operators to reissue with `PUT /api/verify-challenge`; drop the old tables. Correct the lines #101 and #493 wrote about the communication server's addresses and events
- [ ] Add "amended by root ADR 0006" to root ADR 0003 and `auth-server` ADRs 0011, 0012, 0014-0018
- [ ] Build the website. Expected: no broken link
- [ ] Commit: `Document the identity server (#485)`

### Before merging PR 8

- [ ] `./mvnw package`, `e2e/run.sh`, `helm lint` of the four charts: all pass
- [ ] Both charts installed in kind, new and upgraded: signup email arrives, login works, `/internal/password-check` cannot be reached through the ingress
- [ ] A security review of the PR, on `/internal/**`, the token and the outage paths
- [ ] After the merge, close #485; #524 and #525 can start
