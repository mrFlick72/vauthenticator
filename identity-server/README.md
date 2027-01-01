# VAuthenticator Identity Server

Owns the accounts, passwords, roles and groups of a tenant, and answers the authorization server whether a password is
right. The authorization server asks it at every login; the management UI and the communication server call its API. Its
Helm chart is `helm-charts/charts/identity-server`.

See `CONTEXT.md` for the vocabulary and the root `docs/adr/0006` for why it is a separate server.

## API

Every endpoint of this REST API takes an access token of the authorization server, except the password reset, which
the ticket of the link authorizes. An Administrator token passes every scope check.

| Endpoint                                | Scope                                    |
|-----------------------------------------|------------------------------------------|
| `POST /api/accounts` (signup)           | `admin:signup`                           |
| `PUT /api/verify-challenge`             | `admin:email-verify`                     |
| `PUT /api/reset-password-challenge`     | `admin:reset-password`                   |
| `PUT /api/reset-password/{ticket}`      | none, no token                           |
| `PUT /api/accounts/password`            | `admin:change-password`, account holders |
| `GET /api/admin/accounts/{email}/email` | `admin:account-reader`                   |
| `PUT /api/admin/accounts`               | `admin:account-writer`                   |
| `PUT /api/accounts` (own profile)       | none, account holders                    |
| `GET /api/roles`                        | `admin:role-reader`                      |
| `PUT /api/roles`                        | `admin:role-writer`                      |
| `DELETE /api/roles/{roleId}`            | `admin:role-eraser`                      |
| `GET /api/groups`                       | `admin:group-reader`                     |
| `PUT /api/groups`                       | `admin:group-writer`                     |
| `PUT /api/groups/{groupId}/roles`       | `admin:group-writer`                     |
| `DELETE /api/groups/{groupId}`          | `admin:group-eraser`                     |

The password lifecycle rules take `admin:password-lifecycle-editor`. Their requests and answers are in
`docs/password-lifecycle.md`:

- `GET /api/admin/accounts/{userName}/password/lifecycle`
- `PUT` and `DELETE /api/admin/accounts/{userName}/password/lifecycle/{action}`
- `POST` and `DELETE /api/admin/accounts/password/lifecycle/{action}/bulk`

A signup never says which roles or groups the account gets: they are ignored, the account has `ROLE_USER` only and
stays locked until its email is verified. A verification or reset link is only handed on as an event, which the
communication server sends by email.

## Events

Signups and verification and reset challenges are published on the Kafka topic `identity-server-events`, see
`docs/identity-server-events.md`. The topic carries account data and working links: protect it (TLS, SASL, per-server
ACLs, short retention).

## Internal API

The authorization server calls it for logins, signup and password flows. **Never expose it outside the cluster**: route
only `/api/**` from outside.

It takes an access token whose `aud` contains `vauthenticator-identity-server` and whose `scope` contains
`internal:identity`, and which has no `user_name`: it names no account holder and no client app. No Administrator token
passes, and this one gives nothing on `/api/**`. `401` without a valid token, `403` with another one.

All are `POST` with a JSON body. `context` is `{"ipAddress", "userAgent"?, "sessionReference"?}`: the request the
authorization server is answering, which the events name. `sessionReference` is the SHA-256 of the session id, as 64
lowercase hexadecimal digits, never the id itself, because a session id is a credential. A `?` marks what can be left
out.

- `/internal/password-check`: `username`, `password`, `clientAppId`?, `context`. `200` with `PROVEN` and the `account`,
  or `REFUSED` and a `reason`: `BAD_CREDENTIALS`, `LOCKED`, `DISABLED`, `ACCOUNT_EXPIRED` or `CREDENTIALS_EXPIRED`.
- `/internal/account-lookup`: `username`. `200` with the `account`, `null` when there is none. It releases no lock, so it
  may show `accountNonLocked: false` for a Failed-Login Lock that has already expired: only the Password Check decides.
- `/internal/signup`: `email`, `password`, `firstName`, `lastName`, `birthDate`?, `phone`?, `locale`?, `clientAppId`,
  `context`. `201`. A `birthDate`, `phone` or `locale` it cannot read is dropped, as the REST signup does. `422`:
  `ACCOUNT_EXISTS`, `PASSWORD_POLICY`.
- `/internal/reset-password-challenge`: `email`, `context`. `204`, also for an unknown email.
- `/internal/password-reset`: `ticket`, `newPassword`, `context`. `204`. `422`: `INVALID_TICKET`, `PASSWORD_POLICY`.
- `/internal/email-verification`: `ticket`, `context`. `204`. `422`: `INVALID_TICKET`.
- `/internal/mandatory-password-change`: `username`, `newPassword`, `context`. `204`. `422`: `PASSWORD_POLICY`,
  `ACCOUNT_NOT_FOUND`.

The `account` of the Password Check and of the lookup has a `mandatoryAction`:

- `NO_ACTION`: the caller goes on with the login.
- `RESET_PASSWORD`: the caller has the account holder set a new password, through `/internal/mandatory-password-change`,
  before the login goes on.

A `422` has a `message` and a `reason`. A body that cannot be read is `400`. Examples of requests and answers are in
`src/test/resources/internal-api/`.

## Configuration

The API listens on port 8080. The actuator listens on port 8081 (`management.server.port`), which is never exposed
outside the cluster.

Apply `src/main/resources/data/schema.sql` to the database first: the server does not create its tables.

An installation that upgrades from 0.10 copies its accounts instead, and runs no Tenant Setup: see
`docs/upgrade-0.11.md`.

On a new one, then run the Tenant Setup: it creates the role `ROLE_USER`, which must exist before the first signup, and
the first Administrator. Each server has its own, run in this order: communication server, identity server,
authorization server. See `docs/management.md`, also for the clean-up of expired Tickets.

```yaml
spring:
  datasource:                             # this server's own database
    url: jdbc:postgresql://postgres:5432/identity
    username: ${DATABASE_USER}
    password: ${DATABASE_PASSWORD}
  data:
    redis:
      host: redis
  kafka:                                  # Spring Boot's keys, TLS and SASL included
    bootstrap-servers: kafka:9092

identity:
  front-channel-base-url: https://auth.example.com  # required: where the pages of the verification and reset links are
  authorization-server:                   # required: the keys that verify the tokens of the API's callers
    jwk-set-uri: https://auth.example.com/oauth2/jwks
  cors:
    allowed-origins: https://management.example.com  # the management UI and every other browser app that calls the API
  role:
    protected-from-delete: ROLE_USER,VAUTHENTICATOR_ADMIN  # the default: these roles cannot be deleted
  cache:
    role:                                 # the Redis cache of the roles, off by default
      enabled: false
      ttl: 1h
      name: identity_role_cache
    account:                              # the Redis cache of the accounts, without passwords, off by default
      enabled: false
      ttl: 1h
      name: identity_account_cache

# password and login were the authorization server's until 0.10, with the same names: copy the values of your installation
password:
  policy:
    minSize: 1
    minSpecialSymbol: 1
    enablePasswordReusePrevention: true   # refuses the passwords of the history
  password-history:
    history-evaluation-limit: 1           # how many past passwords are refused
    max-history-allowed-size: 3           # how many are kept
  password-life-cycle:
    cron: "0 0 * * * *"                   # when the lifecycle rules are evaluated, hourly by default; every replica evaluates them

ticket:
  ttl:                                    # how long the links work
    reset-password: 15m
    email-verification: 24h

login:
  failed-login-lock:
    threshold: 5                          # consecutive wrong passwords that lock the account, 0 or less for no lock
    duration: 1m                          # how long the lock lasts

messaging:
  publish-timeout: 10s                    # how long a publish waits for the broker, the default

management:
  endpoints:
    web:
      exposure:                           # only health by default, see docs/management.md
        include: "health,tenant-setup,database-clean-up"

tenant-setup:
  admin-account:                          # the first Administrator, set both: the defaults are for local use only
    email: admin@example.com
    password: ${ADMIN_PASSWORD}

event:
  channel: identity-server-events         # the default: the topic of the events
  consumer:
    enable:
      logger-event-consumer: false        # writes every event to the log, with the username it happened to
```

The keys of the authorization server are kept for up to 5 minutes. After one is deleted there, tokens signed with it may
be accepted for that long: restart every replica of this server to stop that at once.

The server starts when the authorization server or the broker cannot be reached. While the broker is down, what
publishes an event fails after `messaging.publish-timeout`, with what it had already stored: a signup keeps its account,
which is then refused as existing, so its holder needs a new verification challenge.

### Password hashing

Passwords are hashed with bcrypt. Both settings below are needed for Argon2; with only the second one the server does
not start, and `password-encoder.implementation: argon2` changes nothing.

```yaml
password-encoder:
  implementation:
    bcrypt: false
    argon2: true
```

This must be the same as on the authorization server, or the passwords copied from it stop matching.

## Telemetry

Traces, metrics and logs can go to an OpenTelemetry collector; nothing is sent by default. See
`platform/docs/telemetry.md`.

## Build

From the repo root: `./mvnw package -pl identity-server -am`, then
`docker build -f identity-server/application.Dockerfile identity-server`.

`-am` also runs the platform's tests, which need LocalStack. Without it, install the platform once with
`./mvnw install -pl platform/platform-parent,platform/platform,platform/platform-otel-extension -DskipTests` and leave
`-am` out.
