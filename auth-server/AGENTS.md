# VAuthenticator Agent Guide

## Purpose

This repository contains the VAuthenticator authorization server. It is a Spring Boot 4 application written in Kotlin that provides OAuth2 Authorization Server and OpenID Connect capabilities, plus account lifecycle, MFA, password flows, role/group management, and a small React/TypeScript frontend asset bundle for user-facing pages.

The main application entry point is [src/main/kotlin/com/vauthenticator/server/VAuthenticatorApplication.kt](src/main/kotlin/com/vauthenticator/server/VAuthenticatorApplication.kt).

Use this guide for any work under `auth-server`. Per the repo root instructions, this file takes precedence over the monorepo-level `AGENTS.md` for this subtree.

The relevant skills if available, for working in this repository include: $kotlin-patterns $kotlin-specialist $kotlin-springboot  $kotlin-testing

As additional capability I would suggest to use the context7 MCP server to gain more details if needed

## Stack

- Backend: Spring Boot 4.0.x, Kotlin 2.3, Java 25
- Security: Spring Security, Spring Authorization Server, OAuth2 Resource Server
- Persistence: PostgreSQL (DynamoDB was removed in 0.10, ADR 0012)
- Database access: `JdbcClient` only (root AGENTS.md, "Database access"). The single exception is Spring Authorization Server's `JdbcOAuth2AuthorizationService`, which accepts only `JdbcOperations`: `AuthorizationServerConfig` builds a `JdbcTemplate` from the `DataSource` for it. Repository tests use `JdbcUtils.jdbcClient`, and `JdbcUtils.dataSource` for a test transaction
- Cache/session: Redis, Spring Session (`spring-boot-starter-session-data-redis`; `spring-session-data-redis` alone configures nothing). What goes in the session is written to Redis with Java serialization: it must be `Serializable`, be of a class `SessionConfig` allows to be read back, and hold no secret, so a failed step uses `SessionSafeFailureHandler` (Spring's own keeps the password as typed). Never read the session cookie by name, and keep nothing about a login in memory: `RedisSessionRegistry` shares what the ID token's `sid` needs. `SharedSessionTest` logs in and out across two servers
- Key management: AWS KMS or plain Java crypto depending on profile
- Templating: Thymeleaf for pages
- Messaging: Kafka (`spring-boot-starter-kafka`, `spring.kafka.*`) through the platform's `MessagePublisher`, for the events other servers react to, such as the communication server sending emails and SMS
- Frontend assets: React 19, TypeScript, webpack, MUI
- Testing: JUnit 5, Spring Boot Test, MockK, Jacoco

## Architecture decisions and conventions

- *Prefer* ?: throw pattern over the requireNotNull. or checkNotNull
- *Prefer* Custom exceptions over generic ones, even if they are unchecked. This helps with error handling and makes it easier to understand the context of the error when it is thrown.
- *Prefer* domain-specific packages and classes over generic ones. This helps to keep the code organized and makes it easier to find the relevant code when working on a specific feature or bug.

## Repository Layout

- `src/main/kotlin/com/vauthenticator/server`: backend source
- `src/test/kotlin/com/vauthenticator/server`: tests
- `src/main/resources`: Spring config, SQL schema, i18n messages, HTML templates
- `src/main/frontend`: React/TypeScript source of the Default Pages and webpack config; Maven builds them (`frontend-maven-plugin`, pinned Node) into the jar under `pages/default` (`target/classes/pages/default`); `-Dskip.npm` skips them. Their source maps go to `target/source-maps`, out of the jar, for the release to publish. Every page renders through `utils/ComponentInitializer.tsx`, whose `ErrorBoundary` shows a message when the page crashes and passes the crash on to the telemetry script
- `docs`: focused feature docs for profiles, management endpoints, MFA, the login workflow, password lifecycle, the Failed-Login Lock, events, and lambda integration
- `local`: local development compose files, sample config, helper script, and HTTP requests
- `iac/terraform`: infrastructure-as-code assets

## Backend Module Map

The backend is organized by domain-oriented packages. The important ones are:

- `account`: account CRUD, signup, the email-verification flow, account repositories and web controllers. The rest of the server asks about accounts only through three ports in `account/domain`: `AccountHolders` (the account without its password), `PasswordChecker` (the Password Check, which also counts the failed logins) and `AccountFlows` (signup, reset, email verification, mandatory password change). They are answered by the identity server over its internal API (`account/adapter/restclient`, root `docs/adr/0006`, `docs/identity-server.md`); `account/adapter/local`, which answered them from this server's tables, is wired to nothing and about to be deleted. `AccountPortsArchitectureTest` fails the build when a login, MFA, OAuth2, OIDC, Lambda or page class uses `AccountRepository`
- emails and SMS: this server never asks for one. A use case dispatches a fact as an event (`SignUpEvent`, and the Challenge Issued events `EmailVerificationChallengeIssuedEvent`, `ResetPasswordChallengeIssuedEvent`, `MfaChallengeIssuedEvent`, each carrying the account holder's values from `Account.profile()` and the secret to deliver, with a payload that is a `SensitivePayload`); `ChannelPublishingEventConsumer` (`events/adapter/messaging`) publishes the events on its explicit list as JSON on `event.channel` (`authorization-server-events`), the secret in a fenced `secret` part, the password of a sign-up never. The contract is this server's (`docs/authorization-server-events.md`, root `docs/adr/0003`): `AuthorizationServerEventsContractTest` compares what it publishes with the examples in `src/test/resources/authorization-server-events/`, which the communication server's tests read too, so change them together and call out the cross-project change. The communication server decides which email or SMS each event calls for, resends welcome emails (reading accounts through `GET /api/admin/accounts/{email}/email` as the client app `vauthenticator-communication-server`, which `ClientApplicationSetUpJob` creates with `admin:account-reader` only), and this server never learns whether a message was delivered
- `events`: the in-process event pipeline (`EventsDispatcher` → `ConsumingEventsCollector` → `EventConsumer`s) that every domain event and wrapped Spring authentication event goes through; each event carries the request context (IP, user agent, SHA-256 session reference), see `docs/events.md` and ADR 0016. The pipeline, `VAuthenticatorEvent`, `RequestContext`, `EventConsumerConfig`, the publishing dispatcher and the event logger come from the platform (`com.vauthenticator.platform.events`); the event subclasses (typed `Email`/`ClientAppId` constructors, extending `VAuthenticatorEvent` directly), their consumers, `SpringEventEventsDispatcher` (listens for Spring Security authentication events, decides which client app each is for and hands it to the dispatcher) stay here; the dispatcher, the collector and the event logger are the platform's `PublishingEventsDispatcher<VAuthenticatorEvent>`, `ConsumingEventsCollector<VAuthenticatorEvent>` and `LoggingEventConsumer<VAuthenticatorEvent>`, declared in `EventsConfig`. A payload that must never be logged implements the platform's `SensitivePayload`, as `Password` does
- `keys`: signing/encryption key generation, storage, and rotation
- `login`: login page, `IdentityAuthenticationProvider` (asks the `PasswordChecker` port whether a login is right), the login workflow (`login/workflow`, see `docs/login-workflow.md`), and the Failed-Login Lock (`login/failedloginlock`, see `docs/failed-login-lock.md`)
- `management`: actuator-style setup and cleanup endpoints, including tenant bootstrap
- `mfa`: MFA enrollment, challenge, association, and login workflow integration. Every use case that reads or changes an account's devices calls `AssociateVerifiedEmail` first, which makes the verified email a device once per account and email (`MFA_EMAIL_ASSOCIATION`, no foreign key: accounts are leaving this database)
- `oauth2`: authorization storage, registered client adaptation, and token enhancement
- `oidc`: RP-initiated logout, OIDC Session Management, userinfo, and ID token enrichment
- `password`: password reset, change, generation, policy/history logic, and password lifecycle rules (`domain/lifecycle`) evaluated by a scheduled job
- `role`: groups, roles, and permission validation
- `ticket`: ticket creation and storage used by multi-step flows; a ticket expires on read after a lifetime per purpose (`ticket.ttl.*`, ADR 0014)
- `page`: the `Page` enum (one entry per webpack entry, checked by `PageTest`) used by the page controllers for `assetBundle`, `PageLocation`, the storage path pages are served from and seeded to, and `BrowserTelemetry` (`browser-telemetry.*`, off by default, root ADR 0005): what the two templates tell the platform's telemetry script, which they load before the page. A new call in a page goes in its `CALLS`, or `BrowserTelemetryTest` fails
- `web`: shared MVC/web helpers, error pages, static assets, CORS configuration
- Document storage (S3 or file system, `document.*` keys) comes from the platform (`platform/platform`, `com.vauthenticator.platform.document`). The auth server keeps its own Document Types and caches: `PageDocumentType` and the static-asset cache in `PageConfig`; the email and SMS templates are the communication server's Documents. Its `S3Client` bean (`AwsConfig`) is the one the platform uses when `document.engine=s3`
- `config`: Spring configuration for auth server, AWS, security, time, and the opt-in Redis cache regions (`CacheConfig`, on top of the platform's `com.vauthenticator.platform.cache`); each domain's beans live in a config class in its own package (for example `AccountConfig`, `RoleRepositoryConfig`)

The package structure generally follows `api`, `domain`, `adapter`, and `web` subpackages where applicable.

## Frontend

The frontend is not a standalone SPA. It builds page-specific bundles that are served by the backend.

Important locations:

- `src/main/frontend/app/login`
- `src/main/frontend/app/mfa`
- `src/main/frontend/app/signup`
- `src/main/frontend/app/reset-password`
- `src/main/frontend/app/change-password`
- `src/main/frontend/app/errors`
- `src/main/frontend/app/component`

Webpack entry points are defined in `src/main/frontend/webpack.config.js`; each one is a `Page` entry. The bundles are Default Pages: they ship in the jar only as a starting point, `POST /actuator/tenant-setup` (`DefaultPageSetUpJob`) saves them into the document store at the `PageLocation` path, and `StaticController` serves them from there. A new page needs a webpack entry and a `Page` entry. The local helper builds them through Maven and copies them into the filesystem-based asset/template layout used for local development.

## Runtime Profiles

Profile behavior is documented in `docs/profiles.md`.

- `kms`: use AWS KMS for key management
- omit `kms`: use plain Java crypto-based key management

When KMS is not enabled, the application expects a master-key storage configuration in Spring properties.

## Local Development

The local environment depends on multiple services: PostgreSQL, LocalStack (KMS emulation), Redis and Kafka, plus the communication server for emails and SMS. See `local/readme.md` and `local/docker-compose.yml`.

Local hostnames expected by the project:

- `local.api.vauthenticator.com`
- `local.management.vauthenticator.com`

Useful local endpoint:

- `POST /actuator/tenant-setup` provisions a default local tenant, including the Default Pages (run it on a new tenant only, after the communication server's own tenant setup, see `docs/management.md`)

The local docs also describe default admin/client credentials and the frontend/document filesystem mode:

```yaml
document:
  engine: file-system
  fs-base-path: dist
```

## Build And Test Commands

Backend (the Maven wrapper lives at the repo root: the root aggregator `pom.xml` builds the platform (`platform/`), then auth-server; its parent is `platform/platform-parent`, see the root `docs/adr/0001`):

- from the repo root: `./mvnw test -pl auth-server -am`
- from the repo root: `./mvnw package -pl auth-server -am` (also builds the Default Pages; add `-Dskip.npm` for backend-only runs, then `DefaultPageSetUpJobTest` needs pages built by an earlier run)
- `./mvnw install -DskipTests` once from the repo root, then `../mvnw spring-boot:run` from `auth-server`

Use a Java 25 runtime/toolchain for Maven builds and local runs. The application image is based on `amazoncorretto:25.0.5-al2023`; the root `.github/scripts/check-jdk-floor.sh` runs in CI between `docker build` and `docker push` and fails when the image JDK is older than the floor (today `25.0.5.1`, the Java4Shell and eMudhra fix, #447). The floor is set once in that script for every server image: raise it there at the next JDK CVE.

Frontend:

- `cd src/main/frontend && npm install`
- `cd src/main/frontend && npm run build`
- `cd src/main/frontend && npm run production-build`
- `cd src/main/frontend && npm run watch`

Combined local asset/template build:

- `bash local/build-frontend.sh`

Note: `local/build-frontend.sh` rebuilds the Default Pages through Maven and copies them into the local filesystem-based document/template layout, for page work without running the tenant setup again.

## Management And Feature Endpoints

Documented custom management endpoints:

- `POST /actuator/database-clean-up`
- `POST /actuator/tenant-setup`

Documented MFA endpoints (see `docs/mfa.md`):

- `POST /api/mfa/enrollment`
- `POST /api/mfa/associate` (failures carry a `reason`: `WRONG_CODE`, `INVALID_TICKET`, `ALREADY_ASSOCIATED`; redeems only `mfaEnrollment` tickets of the caller, at most five codes checked per ticket, counted in `TICKET.code_attempts` before the check, which needs a manual `ALTER TABLE` on existing databases; ADR 0013)
- `GET /api/mfa/enrollment` (`associated=true|false|all`, default `true`: associated devices only; also used by the login MFA page via the session; ADR 0015)
- `PUT /api/mfa/device`
- `DELETE /api/mfa/enrollment/{mfaDeviceId}` (revoke a device; rules in ADR 0009)
- `PUT /api/mfa/challenge` (also used by the login MFA page via the session)

Documented password lifecycle endpoints (scope `admin:password-lifecycle-editor`, see `docs/password-lifecycle.md`):

- `PUT /api/admin/accounts/{userName}/password/lifecycle/{action}`
- `GET /api/admin/accounts/{userName}/password/lifecycle`
- `DELETE /api/admin/accounts/{userName}/password/lifecycle/{action}`
- `POST /api/admin/accounts/password/lifecycle/{action}/bulk` (account pattern, e.g. `*@gmail.com`)
- `DELETE /api/admin/accounts/password/lifecycle/{action}/bulk?accountPattern=...`

The password lifecycle domain vocabulary is defined in `CONTEXT.md`.

Lambda-based token customization is supported when `vauthenticator.lambda.aws.enabled=true`. The documented default lambda name is `vauthenticator-token-enhancer`.

## Conventions For Changes

- Keep changes within the existing domain package boundaries. If a feature belongs to account, MFA, password, or OAuth concerns, extend that domain rather than adding generic helpers at the root.
- Prefer existing package patterns: `api` for HTTP endpoints, `domain` for business logic and contracts, `adapter` for integrations, `web` for MVC/page concerns.
- Check both backend and frontend paths when changing user flows like login, signup, password reset, MFA, or error pages.
- If a change affects frontend bundles, verify whether frontend assets must be rebuilt or copied for the local filesystem-based setup. Email and SMS templates live in the communication server.
- Be careful with profile-specific behavior. Key management has both an AWS KMS and a plain-Java implementation; persistence is PostgreSQL only.
- The account, role and client-application Redis caches are opt-in (`vauthenticator.cache.<region>.enabled`) and wired by the `*RepositoryConfig` classes. Any code that writes account tables without going through `CachedAccountRepository` must evict the account cache (a decorator such as `AccountCacheEvictingFailedLoginLockRepository`) and have a test that a cached account reflects the write. See ADR 0012.
- Write client-controlled text (a typed username, a client id, a request header) to logs through `String.escapedForLog()` (the platform `com.vauthenticator.platform.extensions`, `LogExt.kt`), never raw, so it cannot forge or disguise log lines. Events carry the request context (IP, user agent, SHA-256 session reference) of the request they are created in; never log a raw session id (ADR 0016).
- Tests are organized near the same domain names in `src/test/kotlin/com/vauthenticator/server`.
- `/api/**` authorization lives in the controllers, not in `WebSecurityConfig`. A JWT-only handler binds `Authentication?` and calls `PermissionValidator.validate(authentication, scopes)` (or `jwtAuthenticationOf(authentication)` when there is no scope to check), which returns the validated `JwtAuthenticationToken`. Never bind `JwtAuthenticationToken` directly: `/api/**` `.authenticated()` also accepts browser sessions, so a session caller would get a `500` instead of a `401`. Cover each JWT-only handler with a standalone controller test for "session user, even an admin → `401`". See ADR 0007. Session-aware handlers (browser flows) call `validate(authentication, session, scopes)`; a request without a resolvable session client app gets `403`. Ticket-based flows authorize by the ticket: set a purpose in the ticket context when issuing it and check it when redeeming (ADR 0008).
- The one exception to controller-level authorization is administration: only an Administrator (a JWT with `admin:full-access` or the `VAUTHENTICATOR_ADMIN` role, `JwtAuthenticationToken.isAdministrator()`) can give or take away an account's `VAUTHENTICATOR_ADMIN` role, or write a client app that has or would get `admin:full-access`. Every use case that writes accounts or client apps calls `AccountAdministration` / `ClientApplicationAdministration` just before `save`/`create`/`delete`, even when it does not change administration; `AdministrationArchitectureTest` fails the build otherwise, so a new writer must call the check too. Those services ask the `Administration` domain port, whose adapter `SecurityContextAdministration` (`role/adapter/security`) is the only place that reads the Spring Security context; keep Spring types out of `role/domain`. A rejection is `AdministrationRequiredException` → `403`. Tenant setup calls the checks with no caller: only `TenantInitConfig` wires the file-private `TenantSetUpAdministration`, which always allows. Only an Administrator manages an Administrator account; an Administrator manages every account; granular scopes (M2M included) manage only accounts that are not Administrators; every account holder manages their own account only through the self-service flows. Any new admin operation on someone else's account must follow the table in ADR 0018: admin use cases on someone else's account (`AccountUpdateAdminAction`, single-account password lifecycle rules) call `AccountAdministration.checkManage`, while the account holder's own flows do not; bulk password lifecycle operations skip the accounts the caller cannot manage (`managesEveryAccount`/`canManage`) and answer `207` with no detail of what was skipped, logging only the count. Writers of password lifecycle rules are covered by `AdministrationArchitectureTest` too. Use-case tests use `AdministrationFixture`; standalone MockMvc `.principal(...)` does not fill the security context, so tests that exercise the real adapter set `SecurityContextHolder` themselves. The granular `admin:*` scopes are not part of the rule: `admin:client-app-writer` gives or takes them away on any client app that is not an Administrator, even scopes it does not hold (ADR 0019); a new scope that grants administration must be added to `ClientApplicationAdministration`. See ADR 0017, ADR 0018 and ADR 0019.
- The scope `internal:identity` is reserved to this server's own token for the identity server (root `docs/adr/0006`), signed by `InternalTokenFactory` (`account/adapter/restclient`): never log that token, nor put it in an event or a span. `ClientApplicationAdministration.checkSave` refuses the scope on any client app, for everyone, with `400`, so tenant setup calls it too. `InternalScopeGuard` refuses with `invalid_scope` any token about to carry it: keep it the last call of `jwtCustomizer`, after whatever adds claims, and keep every access token a JWT, since an opaque one would not pass there. `InternalTokenRefusingJwtDecoder` makes this server's own APIs answer `401` to it. Keep the scope out of `AVAILABLE_SCOPES`, which discovery publishes.
- The identity server may not answer: `IdentityServerUnavailableException` is never a refusal (`docs/identity-server.md`). Let it reach `IdentityServerUnavailableFilter`, which answers `503`; a broad `catch` above `AccountHolders`, `PasswordChecker` or `AccountFlows` rethrows it first. Never retry a request to it, never quote what was asked in a log line or an exception message, and share an example of `identity-server/src/test/resources/internal-api/` in the adapter tests. A test of the whole server gives `identity-server.base-url` a `StubIdentityServer`.
- Architecture decisions are recorded in `docs/adr/`. Read the related ADRs before changing authorization, and add a new one when a decision changes.
- The login workflow (MFA, then mandatory password change) is checked on every `/oauth2/authorize` by `LoginWorkflowFilter`, not only after `POST /login`. A step is a `LoginWorkflowHandler` listed in order in `LoginWorkflowEngine`; a step page records its step as passed through `LoginWorkflowEngine.stepPassed`, and passed steps last for the session. See `docs/login-workflow.md` and ADR 0010.
- The Failed-Login Lock reuses the account's locked flag; `Account.lockedUntil` marks it temporary (ADR 0011). Change the lock state only through `Account.lock()` (lasting), `lockUntil(end)` (temporary) and `unlock()`, never `copy(accountNonLocked = ...)`, or a stale `lockedUntil` can unlock an admin lock. Failed logins are counted, and an expired lock is lifted, inside the Password Check (`LocalPasswordChecker`), so the check must run once per login: `IdentityAuthenticationProvider` is built in `WebSecurityConfig` and is not a bean, or Spring would also give it to the parent authentication manager and a wrong password would count twice (`PasswordLoginTest`). MFA and change-password failures do not go through it. Applying and lifting the lock go through `FailedLoginLockRepository` conditional updates (`JdbcFailedLoginLockRepository`), not a save of an account read earlier, so applying a lock never overwrites an admin or lifecycle lock and only one login publishes an expiry. Other account updates, such as an admin save or a password reset or change, still save the whole account and the last write wins: one that races a lock being applied can erase it. The PostgreSQL `ACCOUNT.locked_until` column needs a manual `ALTER TABLE` on existing databases (see `docs/failed-login-lock.md`).
- The logout support is RP-initiated OIDC logout plus session-management state cleanup. Do not describe `/oidc/logout` as OIDC Front-Channel Logout unless the front-channel metadata and iframe fan-out flow are implemented.

## Files Worth Reading First

- `pom.xml`
- `local/readme.md`
- `docs/profiles.md`
- `docs/management.md`
- `docs/mfa.md`
- `docs/login-workflow.md`
- `docs/password-lifecycle.md`
- `docs/failed-login-lock.md`
- `docs/events.md`
- `docs/identity-server.md`
- `docs/lambda.md`
- `docs/adr/`
- `src/main/kotlin/com/vauthenticator/server/config/AuthorizationServerConfig.kt`
- `src/main/kotlin/com/vauthenticator/server/config/WebSecurityConfig.kt`
- `src/main/frontend/webpack.config.js`

## Practical Notes For Future Agents

- `application.yml` at the root resource level is intentionally minimal, so expect most behavior to come from profile-specific or component-specific configuration classes and local overrides.
- Scheduling is enabled with `@EnableScheduling` on `VAuthenticatorApplication`. The password lifecycle job runs on the `password.password-life-cycle.cron` Spring cron expression (six fields, seconds first; defaults to `0 0 * * * *`, every hour).
- The local helper scripts and docs are important in this project because a large part of the runtime setup lives outside the default Spring Boot process.
