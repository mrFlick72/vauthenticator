# VAuthenticator Identity Server Agent Guide

## Purpose

The identity server owns accounts, passwords, roles and groups, and is the only server that can say whether a
password is right. The decision and its trade-offs are in the root `docs/adr/0006`; the vocabulary is in `CONTEXT.md`.

The authorization server asks it about accounts through its internal API, `/internal/**`, and keeps the pages, the
sessions, the tokens and MFA. The management UI and the communication server call `/api/**`.

Main entry point: `src/main/kotlin/com/vauthenticator/identity/IdentityServerApplication.kt`.

## Stack

- Spring Boot 4, Kotlin, Java 25, built on `vauthenticator-platform` (parent `platform/platform-parent`)
- PostgreSQL through `JdbcClient`, Redis for caches and counters
- Messaging: Kafka (`spring-boot-starter-kafka`, `spring.kafka.*`) through the platform's `MessagePublisher`, for the
  events other servers react to
- APIs: Spring Security OAuth2 resource server, access tokens of the authorization server only: the `JwtDecoder`
  requires the `scope` claim
- Tests: JUnit 5, MockK, ArchUnit, against a real PostgreSQL and Redis

## Package Map (`com.vauthenticator.identity`)

- `config`: the wiring the domains share: the API security filter chain, `ApiPermissions` (the check every REST
  endpoint makes on the caller's access token), `InternalApiSecurityConfig` (the filter chain of the internal API),
  `InternalApi` (what its endpoints share), `InternalApiExceptionAdvice` (its refusals), `TokenClaims` (the account
  holder, `user_name`, and the client app, `aud`, of that token), `ApiExceptionAdvice` (the 401 and 403), `CacheConfig`
  (the opt-in Redis regions), `EventsConfig` (the consumers of the events, in order) and `TimeConfig` (the clock)
- `account`: accounts, signup, email verification and their APIs, wired by `AccountConfig`
  - `domain`: `Account` (no password), `AccountProfile` (what events carry), `AccountRepository`,
    `AccountAdministration` (who may write which account), `SaveAccount` (the account holder's own profile),
    `UpdateAccountAsAdmin`, `CreateFirstAdministrator` (the Tenant Setup only) and `FailedLoginLockReleasedEvent`
  - `domain/signup`: `SignUp` and `SignUpEvent`
  - `domain/emailverification`: `IssueEmailVerificationChallenge`, `VerifyEMail` (internal API only) and the consumer
    that follows a signup with a challenge
  - `adapter/jdbc`, `adapter/redis` (the cached form of an account); `CachedAccountRepository` sits in `adapter`
  - `adapter/messaging`: `ChannelPublishingEventConsumer`, which publishes the events of `account` and `password`
  - `api`: `/api/accounts`, `/api/admin/accounts`, `/api/verify-challenge` and `InternalAccountEndPoint`
- `password`: passwords, their reset and change, and the Password Check; wired by `PasswordConfig` (storage, policy,
  history, reset and change), `PasswordCheckConfig` (the check and the Failed-Login Lock) and
  `PasswordLifeCycleConfig` (the lifecycle rules, and scheduling)
  - `domain`: `AccountPasswords` (the only way to read or change the password of a stored account), `PasswordHasher`,
    `PasswordPolicy`, `PasswordHistoryRepository` and `CheckPassword`
  - `domain/resetpassword` (`IssueResetPasswordChallenge`, `ResetPassword`) and `domain/changepassword`
    (`ChangePassword`, `CompleteMandatoryPasswordChange`, internal API only)
  - `api`: `/api/reset-password-challenge`, `/api/reset-password/{ticket}`, `/api/accounts/password`,
    `/api/admin/accounts/**/password/lifecycle` and `InternalPasswordEndPoint`
  - `domain/lifecycle`: `PasswordLifeCycleRules` (what an admin does with the rules), `EvaluatePasswordLifeCycleRules`
    (what the job does) and `PasswordLifeCycleRepository`; `adapter/scheduling` triggers the job
    (`docs/password-lifecycle.md`)
  - `domain/failedloginlock`: `FailedLoginLock`, its `ConsecutiveFailedLogins` and `FailedLoginLockRepository` ports
    and `FailedLoginLockAppliedEvent`; the release event is in `account`, because an admin unlock publishes it too
  - `adapter/jdbc`, `adapter/redis` (the count of failed logins), `adapter/spring` (bcrypt and Argon2); the two
    `AccountCacheEvicting*` decorators sit in `adapter`
- `ticket`: the one-time proofs behind the links, wired by `TicketConfig`
  - `domain`: `Ticket`, `TicketCreator` and `TicketRepository`; `adapter/jdbc`
- `role`: roles and groups, wired by `RoleConfig`
  - `domain`: `Role`, `Group`, `RoleRepository`, `GroupRepository` and `Administration` (is the caller an Administrator)
  - `adapter/jdbc`, `adapter/redis` (the cached form of the roles), `adapter/security` (the one definition of an
    Administrator token); `CachedRoleRepository` and the two `AccountCacheEvicting*` decorators sit in `adapter`
  - `api`: `/api/roles` and `/api/groups`
- `management`: the actuator endpoints for operators, `tenant-setup` and `database-clean-up`, wired by
  `TenantSetUpConfig` (`docs/management.md`)

The database schema is `src/main/resources/data/schema.sql`. The server does not run it: the operator does.

The server is split by domain, each with its own `domain`, `adapter/<technology>`, `api` where it has endpoints, and
its wiring class in the domain's root package.
There is no `web`: account holders' pages stay on the authorization server.

## Internal API

`POST /internal/**` is what the authorization server calls for logins, signup and password flows (README for the
paths). It must never be exposed outside the cluster.

- Its check reads the claims of the token: `aud` contains `vauthenticator-identity-server` and `scope` contains
  `internal:identity`, and there is no `user_name`. Never `ApiPermissions`, a role or an authority. Every path under
  `/internal` has it, mapped or not, and `InternalApiSecurityTest` goes over the registered ones.
- An endpoint is annotated `@InternalEndPoint`, lives under `/internal`, calls `context.actFor()` before its use case,
  so that events name the browser, and answers types of its own, never `Account`.
- `src/test/resources/internal-api/*.json` are the contract: `InternalApiContractTest` answers them here and the
  authorization server's tests read the same files, so a change to one is a change of both servers.

## Configuration

- `identity.authorization-server.jwk-set-uri` (required): the keys that verify the callers' tokens.
- `identity.front-channel-base-url` (required): where the pages of the verification and reset links are.
- `identity.cors.allowed-origins`: see below.
- `tenant-setup.admin-account.*`: the first Administrator.
- `ticket.ttl.{reset-password,email-verification}`: how long a link works, 15 minutes and 24 hours.
- `identity.role.protected-from-delete`: the Protected Roles, `ROLE_USER,VAUTHENTICATOR_ADMIN` by default.
- `identity.cache.role.{enabled,ttl,name}`: the Redis cache of the roles, off by default.
- `identity.cache.account.{enabled,ttl,name}`: the Redis cache of the accounts, off by default.
- `password.policy.*`, `password.password-history.*`: the password policy and history.
- `password.password-life-cycle.cron`: when the lifecycle rules are evaluated, hourly by default. A test that starts
  the whole server sets it to `-`, so the job never runs in the middle of another test.
- `password-encoder.implementation.{bcrypt,argon2}`: see the README.
- `login.failed-login-lock.{threshold,duration}`: the Failed-Login Lock, 5 and 1 minute by default.
- `event.consumer.enable.logger-event-consumer`: writes every event to the log, off by default.
- `spring.kafka.*`: the broker. `event.channel`: the events Channel, `identity-server-events` by default.

## Conventions For Changes

- Dependencies point inward, and `HexagonalArchitectureTest` fails the build otherwise: a `domain` uses only itself,
  the other domains' `domain`, the JDK, Kotlin, SLF4J and the platform's `extensions` and `events`; only the wiring
  knows the adapters; a domain never uses another domain's `adapter` or `api`.
- A write of several statements runs in the JDBC adapter's `TransactionOperations`, not in `@Transactional`.
- A stored account changes through `AccountRepository.update`, which reads it from the database under a row lock:
  checks on the account belong inside its change, which receives the stored row. Two writes happen outside it:
  `AccountPasswords` writes the password (a completed mandatory change clears the mandatory action with it), and conditional `UPDATE`s
  (`FailedLoginLockRepository`) apply the Failed-Login Lock and release it when it expires (`docs/failed-login-lock.md`). `update` never writes the
  password.
- A password is hashed and matched outside any database transaction: both are slow on purpose.
- The Password Check and the Failed-Login Lock read accounts from `liveAccountRepository`, never the cache: a lock, a
  changed role or a changed password counts at once.
- Every answer of the Password Check costs one match: the hashing costs the same for an unknown username.
- The accounts copied from the authorization server keep the hashes it made, so a change of an algorithm or of its
  parameters must still match them.
- Deleting a role or a group cascades into accounts, so it clears the account cache.
- Every class that writes accounts (`AccountRepository.update` and `create`, and every method of `AccountPasswords`
  but `hashOf`) or password lifecycle rules (every method of `PasswordLifeCycleRepository` but the finds and
  `updateLastEvaluationDate`, the job excepted) calls `AccountAdministration`, also when it passes the write as a method reference; `AdministrationArchitectureTest` fails
  the build otherwise.
- A use case that sets a password also stores it in the `PasswordHistoryRepository`: no event carries a password or a
  hash.
- A ticket is read and redeemed for one purpose only. A reset checks the policy and hashes before redeeming, so a
  refused password leaves the link usable.
- A use case is a plain class in `domain`, named with a verb and run with `execute`; a `@Bean` function creates it.
- The endpoints that came from the authorization server keep their path, JSON, status codes and scopes.
- A password, hash, Ticket, link, username or email is never in a URL, log line or span of a new endpoint or client.
  Client-controlled text is logged through `escapedForLog()`.
- `docs/identity-server-events.md` is the contract of the events Channel, and
  `src/test/resources/identity-server-events/*.json` its examples, which the communication server's tests read:
  changing either is a cross-project change with it. An event is published only when `ChannelPublishingEventConsumer`
  lists it; adding one changes the contract and its examples too.
- A test of the whole server that publishes imports `RecordingMessagePublisher`: no test needs a broker.
  `UnreachableBrokerTest` is the exception: it runs the real publisher with no broker to reach.
- The server holds no Documents, so it excludes the platform's `DocumentAutoConfiguration`.
- The keys that verify tokens are fetched with the first token, never at startup.
- Browser pages call the API cross-origin (the management UI): `identity.cors.allowed-origins` lists the origins
  allowed, on `/api/**` only; `/internal/**` has no CORS.
- The actuator runs on the management port only (`management.server.port`, 8081 by default), never exposed outside the
  cluster: it has no authentication. Only `health` is exposed by default; an installation exposes `tenant-setup` and
  `database-clean-up` itself (`management.endpoints.web.exposure.include`).
- The Tenant Setup creates the first Administrator with no caller, on an `Administration` private to
  `TenantSetUpConfig` that is never a bean.

## Build And Test

From the repo root:

- `./mvnw test -pl identity-server -am`
- `./mvnw package -pl identity-server -am` builds `target/vauthenticator-identity.jar`

`-am` also runs the platform's tests, which need LocalStack. Without it, install the platform with `-DskipTests` and
leave `-am` out.

The tests need PostgreSQL on `localhost:5432` (user and password `postgres`) and Redis on `localhost:6379`. They use
their own database, `identity_test`, and create it when it is missing.

`upgrade/` has the scripts that move an existing installation's accounts here, and `docs/upgrade-0.11.md` the steps.
`CopyAccountsUpgradeTest` runs them with the `psql` and `pg_dump` of the machine, or with Docker when they are missing.

The image (`application.Dockerfile`, `mrflick72/vauthenticator-identity-k8s`) is built and checked against the JDK floor
by the root workflow `identity-server-build.yml`, which pushes it to Docker Hub.
