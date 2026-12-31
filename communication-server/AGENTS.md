# VAuthenticator Communication Server Agent Guide

## Purpose

The communication server sends the emails and SMS the authorization server's and the identity server's events call
for. It subscribes to the events Channel of each (Kafka, through the platform's messaging), maps each event it knows to one Email
or SMS Type, renders it from the tenant's Email and SMS Templates (platform Documents) with Jinjava, and delivers it
over SMTP or AWS SNS. It also serves the template admin API, the Welcome Resend and its part of the Tenant Setup. It
holds no account data and no database. The decisions and their trade-offs are in the root `docs/adr/0002` and
`docs/adr/0003` (and `docs/adr/0006` for the identity server's Channel); the vocabulary is in `CONTEXT.md`; each
publisher keeps its events contract: `auth-server/docs/authorization-server-events.md`,
`identity-server/docs/identity-server-events.md`.

Main entry point: `src/main/kotlin/com/vauthenticator/communication/CommunicationServerApplication.kt`.

## Stack

- Spring Boot 4, Kotlin, Java 25, built on `vauthenticator-platform` (parent `platform/platform-parent`)
- Messaging: the platform's `MessageSubscription` on Kafka (`spring-boot-starter-kafka`, `spring.kafka.*`)
- Templates: platform Document storage (`document.*`), Jinjava
- Delivery: Spring Mail (SMTP), AWS SNS
- Admin API: Spring Security OAuth2 resource server, JWTs of the authorization server only
- Tests: JUnit 5, MockK, GreenMail, an embedded Kafka broker; no external infrastructure

## Package Map (`com.vauthenticator.communication`)

One domain, split by layer, with a package per feature inside `domain` and `adapter`:

- `domain/event`: `PublishedEvent`, `EventMessages` (the fixed mapping from event type to Email or SMS Type,
  required values checked; unknown types are not for this server), `SendEventMessage` (deadline check, dispatch)
- `domain/message`: `Message` (`EMailMessage`, `SmsMessage`), the one email or SMS sent; `UndeliverableException`,
  `InvalidDestinationException`
- `domain/template`: `EMailType`, `SmsType` (required placeholders), `SetUpDefaultTemplates`; ports `TemplateRepository`,
  `DefaultTemplateReader`, `TemplateRenderer`
- `domain/email`, `domain/sms`: `SendEMail` with `NoReplyEMailConfiguration`, `SendSms`; ports `EMailDelivery`, `SmsDelivery`
- `domain/welcome`: `ResendWelcome`; port `AccountReader`
- `adapter/event/messaging`: `PublishedEventListener` (the `MessageHandler` of both Channels: undeliverable →
  `PermanentFailure`), `JsonPublishedEventReader` (the JSON contract; unknown fields ignored)
- `adapter/template`: `document` (the storage layout), `classpath` (the Default Templates in the jar), `jinjava`
- `adapter/email/javamail`, `adapter/sms/sns`: the deliveries
- `adapter/welcome/restclient`: `RestClientAccountReader`, which reads the account from
  `communication.identity-server.base-url` (by default `communication.authorization-server.base-url`) as the client app
  `vauthenticator-communication-server` of the authorization server (client credentials,
  `spring.security.oauth2.client.registration.vauthenticator`)
- `api`: `/api/email-template`, `/api/sms-template`, `/api/sign-up/welcome` (scope `admin:welcome`), their
  representations, `ApiPermissions`
- `management`: the `tenant-setup` actuator endpoint, for operators only
- `config`: beans, one class per feature, the API security filter chain, the AWS clients, the configuration keys
  (`no-reply.email.*` in `EMailConfig`)

## Conventions For Changes

- Dependencies point inward, and `HexagonalArchitectureTest` fails the build otherwise: `domain` uses only itself, the
  JDK, Kotlin, SLF4J and the platform's `extensions`; only `config` knows the adapters. A new technology is a new
  `adapter/<feature>/<technology>`, named technology first, behind a port in `domain`.
- A use case is a plain class in `domain`, named with a verb and run with `execute`; a `@Bean` function creates it. An
  endpoint that only reads or saves a template calls the port directly. The API speaks representations, never domain
  models. An endpoint for operators goes in `management`, not in `api`.
- A message is never delivered past its event's `validUntil`: `SendEventMessage` drops it and logs it as expired, it is not
  a dead letter. Use the injected `Clock`. An event type this server does not know is let go, never a dead letter:
  events are published for any server.
- Classify every failure: what can never succeed (an invalid event, a template not set up, a destination the
  provider refuses) is an `UndeliverableException`, which the listener turns into a `PermanentFailure`: it goes to the
  dead letter at once. Anything else is thrown as is and retried. A new delivery
  adapter maps its provider's "invalid destination" error to `InvalidDestinationException`, with a test.
- Never log a destination, an account value or anything of an event's `secret` part: codes and links carrying
  tickets. Name an event by id and its message by type only, and pass the id through `escapedForLog`.
- The events contracts are the publishers' (`auth-server/docs/authorization-server-events.md`,
  `identity-server/docs/identity-server-events.md`): the reader tests read their examples from
  `auth-server/src/test/resources/authorization-server-events/` and
  `identity-server/src/test/resources/identity-server-events/`, so a change to one is a cross-project change. A new
  message for an event is a change to `EventMessages` only.
- Events arrive at least once and in no order between Channels. Nothing is remembered about them: an event that arrives
  twice sends its message twice.
- Calls to the authorization server and the identity server use the injected `RestClient.Builder` (root AGENTS.md, "HTTP clients") with the
  OAuth2 client interceptor; the token belongs to this server, not to the caller of the resend.
- Keep the storage layout and configuration keys of the authorization server it took them from: Document Types
  `email` and `sms`, paths `templates/<file>`, `no-reply.email.*`, the AWS credential switches and `aws.<client>.endpointOverride`.
  Operators copy their templates and settings over as they are.
- Browser pages call the template API cross-origin (the management UI): `communication.cors.allowed-origins` lists
  the origins allowed, on `/api/**` only; with none, no other origin can call it from a browser.
- The template API is JWT only and stateless. `ApiPermissions` checks the use case's scope in the controller;
  an Administrator (`admin:full-access` scope or the `VAUTHENTICATOR_ADMIN` authority) passes. Cover a handler with a
  standalone MockMvc test including "no bearer JWT, even a session administrator → 401".
- The actuator, including `tenant-setup`, runs on the management port only (`management.server.port`), never exposed
  outside the cluster. Run this server's Tenant Setup before the authorization server's.

## Build And Test

From the repo root:

- `./mvnw test -pl communication-server -am`
- `./mvnw package -pl communication-server -am` builds `target/vauthenticator-communication.jar`

No test needs external infrastructure. `domain` is tested with doubles for the ports, each adapter against its real
technology (GreenMail, Jinjava, a temporary folder), `api` with standalone MockMvc. The exception is SNS, whose client is
a mock: what matters is telling its errors apart, which an emulator does not reproduce.

`application.Dockerfile` names `JavaMailEMailDelivery.deliver` by its full class name, for its OpenTelemetry span: move
them together. `ApplicationImageTest` checks it.

The image (`application.Dockerfile`, `mrflick72/vauthenticator-communication-k8s`) is built and pushed by the root
workflows `communication-server-build.yml` (every push: build, test, image) and `release.yml`, which also check it against the JDK floor with
the root `.github/scripts/check-jdk-floor.sh`, whose single floor covers every server image.
