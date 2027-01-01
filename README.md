# VAuthenticator

VAuthenticator is an OpenID Connect and OAuth2 authorization server ecosystem. The repository started from an OAuth2 authorization server built during a master thesis and now contains the backend servers, admin UI, and Helm deployment assets.

## Projects

| Project | Purpose |
| --- | --- |
| `auth-server` | Kotlin/Spring Boot authorization server with OAuth2, OIDC, the login and account pages, MFA, client applications, keys, and their management APIs. |
| `communication-server` | Kotlin/Spring Boot server that renders and sends the emails and SMS that the events of the other servers, read from Kafka, call for, and serves the template APIs. |
| `identity-server` | Kotlin/Spring Boot server that owns accounts, passwords, roles and groups, and serves their management APIs. The authorization server asks it at every login: nobody can log in without it. |
| `platform` | Shared parent POM and jar of mechanisms the servers are built on. |
| `management-ui` | Standalone React/TypeScript admin UI for managing clients, accounts, roles, keys, email and SMS templates, and password lifecycle rules. |
| `helm-charts` | Helm charts and chart repository docs for Kubernetes deployment. |
| `e2e` | Playwright end-to-end tests. |
| `website` | Public project website, served at https://vauthenticator.com. |

## Architecture

```mermaid
flowchart TB
    apps["Your applications"] -->|"OAuth2, OpenID Connect"| auth
    browser["Account holder's browser"] -->|"login, signup, password and MFA pages"| auth
    ui["Management UI"] -->|"login, client apps, keys"| auth
    ui -->|"accounts, roles, password lifecycle"| identity
    ui -->|"email and SMS templates"| communication
    auth["Authorization server"] -->|"internal API: password check, accounts"| identity["Identity server"]
    auth -->|"MFA codes issued"| kafka[["Kafka"]]
    identity -->|"signups, email verifications, password resets"| kafka
    kafka --> communication["Communication server"]
    communication -->|"SMTP, AWS SNS"| holder["Emails and SMS"]
    auth --- authdb[("PostgreSQL")]
    identity --- identitydb[("PostgreSQL")]
    auth --- redis[("Redis")]
    identity --- redis
```

The authorization server and the identity server each have a database of their own, and can share one Redis. Key management (AWS KMS or plain Java) and document storage (Amazon S3 or the file system) are left out.

## Features

Backend capabilities include:

- OAuth2 Authorization Server and OpenID Connect support on Spring Boot 4.x and Spring Security 7+
- JWT access token and ID token customization through Lambda integration
- Client application, role, account, and key management APIs
- Signup, welcome email, email verification, password reset, and password change flows
- MFA with one-time codes sent by email or SMS, with self-service device management (enrol, associate, choose the default, revoke)
- Post-login workflow (MFA, then a mandatory password change), checked at every authorization request
- Failed-Login Lock: after too many consecutive wrong passwords (default 5) an account is locked for a while (default 1 minute) (see [identity-server/docs/failed-login-lock.md](identity-server/docs/failed-login-lock.md))
- Password lifecycle rules: force a password reset every N seconds (recurring) or lock an account once N seconds have passed (one-shot), for a single account or in bulk for every account matching a pattern such as `*@gmail.com` (see [identity-server/docs/password-lifecycle.md](identity-server/docs/password-lifecycle.md))
- Email and SMS delivery through the communication server, over SMTP and AWS SNS, from templates an administrator can edit (see [communication-server/README.md](communication-server/README.md))
- RP-initiated logout and OIDC Session Management
- Custom actuator management endpoints for setup and cleanup
- Traces, metrics and logs of the servers sent to an OpenTelemetry collector, off until one is configured (see [platform/docs/telemetry.md](platform/docs/telemetry.md))

Storage and infrastructure options include:

- PostgreSQL persistence, with a database for the authorization server and one for the identity server
- Redis for distributed session storage, opt-in account/role/client application caches, and failed-login counts
- Kafka, required, for the events of the authorization server and the identity server, which the communication server sends emails and SMS for
- AWS KMS-backed keys or local/plain Java key management
- S3 or filesystem-backed document/static asset loading

## Local Development

Add these hostnames to your local hosts file:

```text
127.0.0.1   local.api.vauthenticator.com
127.0.0.1   local.management.vauthenticator.com
```

Start the dependencies, the communication and identity servers and the auth-server, and run the tenant setups, from the auth-server local docs:

- [auth-server/local/readme.md](auth-server/local/readme.md)

Build and serve the management UI locally:

```bash
cd management-ui
cp local/.env.example local/.env
bash build.sh
docker compose -f local/docker-compose.yml up --build
```

If the UI still serves an old bundle or an old `config.json` after a rebuild or a `local/.env` change, force a fresh container from the updated image:

```bash
docker compose -f local/docker-compose.yml up --build --force-recreate
```

The local UI is served from:

- `http://local.management.vauthenticator.com:8085/secure/admin/index`

Runtime auth/API settings are loaded from a static `GET /config.json`, generated at container start by the nginx entrypoint from `local/.env` (see `management-ui/AGENTS.md`).

## Build And Test

| Project | Commands |
| --- | --- |
| root (`pom.xml`) | `./mvnw install` builds `platform/`, `auth-server`, `communication-server` and `identity-server` in one reactor; `./mvnw test -pl auth-server -am` for auth-server only |
| `communication-server` | from the root: `./mvnw test -pl communication-server -am`, `./mvnw package -pl communication-server -am` |
| `identity-server` | from the root: `./mvnw test -pl identity-server -am`, `./mvnw package -pl identity-server -am` |
| `auth-server` | `../mvnw spring-boot:run` after a root `./mvnw install -DskipTests` |
| `auth-server/src/main/frontend` | `npm install`, `npm run build`, `npm run production-build`, `npm run watch` |
| `management-ui/src` | `npm install`, `npm run build`, `npm run production-build`, `npm run watch` |
| `management-ui` | `bash build.sh` |

## Documentation

- [Auth server profiles](auth-server/docs/profiles.md)
- [Auth server MFA](auth-server/docs/mfa.md)
- [Auth server MFA sequence diagrams](auth-server/docs/mfa-sequence-diagrams.md)
- [Auth server login workflow](auth-server/docs/login-workflow.md)
- [How the auth server asks the identity server](auth-server/docs/identity-server.md)
- [Auth server Lambda token customization](auth-server/docs/lambda.md)
- [Auth server management endpoints](auth-server/docs/management.md)
- [Auth server security assessment](auth-server/docs/security-assessment.md)
- [Identity server](identity-server/README.md)
- [Identity server Failed-Login Lock](identity-server/docs/failed-login-lock.md)
- [Identity server password lifecycle](identity-server/docs/password-lifecycle.md)
- [Identity server management endpoints](identity-server/docs/management.md)
- [Upgrading from 0.10 to 0.11](identity-server/docs/upgrade-0.11.md)
- [Communication server](communication-server/README.md)
- [Authorization server events contract](auth-server/docs/authorization-server-events.md)
- [Identity server events contract](identity-server/docs/identity-server-events.md)
- [Management UI agent guide](management-ui/AGENTS.md)
- [Helm chart README](helm-charts/README.md)
