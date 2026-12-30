# VAuthenticator Identity Server

Will own the accounts, passwords, roles and groups of a tenant, and answer the authorization server whether a password
is right. It is being built: nothing calls it yet, and it is not published.

See `CONTEXT.md` for the vocabulary and the root `docs/adr/0006` for why it is a separate server.

## Configuration

The API listens on port 8080.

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

management:
  server:
    port: 8081                            # the actuator, never exposed outside the cluster
```

The server starts when the authorization server cannot be reached.

## Telemetry

Traces, metrics and logs can go to an OpenTelemetry collector; nothing is sent by default. See
`platform/docs/telemetry.md`.

## Build

From the repo root: `./mvnw package -pl identity-server -am`, then
`docker build -f identity-server/application.Dockerfile identity-server`.
