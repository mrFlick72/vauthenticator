# VAuthenticator Identity Server

Will own the accounts, passwords, roles and groups of a tenant, and answer the authorization server whether a password
is right. It is being built: nothing calls it yet, and it is not published.

See `CONTEXT.md` for the vocabulary and the root `docs/adr/0006` for why it is a separate server.

## API

Every endpoint takes an access token of the authorization server. An Administrator token passes every scope check.

| Endpoint                                | Scope                  |
|-----------------------------------------|------------------------|
| `GET /api/admin/accounts/{email}/email` | `admin:account-reader` |
| `PUT /api/admin/accounts`               | `admin:account-writer` |
| `PUT /api/accounts` (own profile)       | none, account holders  |
| `GET /api/roles`                        | `admin:role-reader`    |
| `PUT /api/roles`                        | `admin:role-writer`    |
| `DELETE /api/roles/{roleId}`            | `admin:role-eraser`    |
| `GET /api/groups`                       | `admin:group-reader`   |
| `PUT /api/groups`                       | `admin:group-writer`   |
| `PUT /api/groups/{groupId}/roles`       | `admin:group-writer`   |
| `DELETE /api/groups/{groupId}`          | `admin:group-eraser`   |

## Configuration

The API listens on port 8080. The actuator listens on port 8081 (`management.server.port`), which is never exposed
outside the cluster.

Apply `src/main/resources/data/schema.sql` to the database first: the server does not create its tables.

```yaml
spring:
  datasource:                             # this server's own database
    url: jdbc:postgresql://postgres:5432/identity
    username: ${DATABASE_USER}
    password: ${DATABASE_PASSWORD}
  data:
    redis:
      host: redis

identity:
  authorization-server:                   # required: the keys that verify the tokens of the API's callers
    jwk-set-uri: https://auth.example.com/oauth2/jwks
  cors:
    allowed-origins: https://management.example.com  # the management UI, which calls the API from the browser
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

# password and login keep the authorization server's names and defaults: copy the values of your installation
password:
  policy:
    minSize: 1
    minSpecialSymbol: 1
    enablePasswordReusePrevention: true   # refuses the passwords of the history
  password-history:
    history-evaluation-limit: 1           # how many past passwords are refused
    max-history-allowed-size: 3           # how many are kept

login:                                    # the authorization server's keys and defaults here too
  failed-login-lock:
    threshold: 5                          # consecutive wrong passwords that lock the account, 0 or less for no lock
    duration: 1m                          # how long the lock lasts

event:
  consumer:
    enable:
      logger-event-consumer: false        # writes every event to the log, with the username it happened to
```

The server starts when the authorization server cannot be reached.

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
