# VAuthenticator Identity Server Agent Guide

## Purpose

The identity server will own accounts, passwords, roles and groups, and be the only server that can say whether a
password is right. The decision and its trade-offs are in the root `docs/adr/0006`; the vocabulary is in `CONTEXT.md`.

It is being built beside the authorization server, which still owns all of this and does not call it yet. Until the
cutover a fix in `account`, `password`, `role`, `ticket` or `failedloginlock` goes to both servers.

Main entry point: `src/main/kotlin/com/vauthenticator/identity/IdentityServerApplication.kt`.

## Stack

- Spring Boot 4, Kotlin, Java 25, built on `vauthenticator-platform` (parent `platform/platform-parent`)
- PostgreSQL through `JdbcClient`, Redis for caches and counters
- API: Spring Security OAuth2 resource server, JWTs of the authorization server only
- Tests: JUnit 5, MockK, ArchUnit, against a real PostgreSQL and Redis

## Package Map (`com.vauthenticator.identity`)

Only `config` exists today: the wiring the domains share, such as the API security filter chain.

Still to come: the domains `account`, `password`, `role` and `ticket`, since the server is split by domain, each with its
own `domain`, `adapter/<technology>`, `api` where it has endpoints, and its wiring class in the domain's root package;
and `management`, for actuator endpoints, for operators only. There is no `web`: account holders' pages stay on the
authorization server.

## Conventions For Changes

- Dependencies point inward, and `HexagonalArchitectureTest` fails the build otherwise: a `domain` uses only itself,
  the other domains' `domain`, the JDK, Kotlin, SLF4J and the platform's `extensions` and `events`; only the wiring
  knows the adapters; a domain never uses another domain's `adapter` or `api`.
- A use case is a plain class in `domain`, named with a verb and run with `execute`; a `@Bean` function creates it.
- An endpoint that moves here from the authorization server keeps its path, JSON, status codes and scopes.
- A password, hash, Ticket, link, username or email is never in a URL, log line or span of a new endpoint or client.
  Client-controlled text is logged through `escapedForLog()`.
- The server holds no Documents, so it excludes the platform's `DocumentAutoConfiguration`.
- The keys that verify tokens are fetched with the first token, never at startup.
- Browser pages call the API cross-origin (the management UI): `identity.cors.allowed-origins` lists the origins
  allowed, on `/api/**` only.
- The actuator runs on the management port only (`management.server.port`, 8081 by default), never exposed outside the
  cluster: it has no authentication.

## Build And Test

From the repo root:

- `./mvnw test -pl identity-server -am`
- `./mvnw package -pl identity-server -am` builds `target/vauthenticator-identity.jar`

`-am` also runs the platform's tests, which need LocalStack. Without it, install the platform with `-DskipTests` and
leave `-am` out.

The tests need PostgreSQL on `localhost:5432` (user and password `postgres`) and Redis on `localhost:6379`. They use
their own database, `identity_test`, and create it when it is missing.

The image (`application.Dockerfile`, `mrflick72/vauthenticator-identity-k8s`) is built and checked against the JDK floor
by the root workflow `identity-server-build.yml`. It is not published yet.
