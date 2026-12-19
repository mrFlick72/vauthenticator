# VAuthenticator Communication Server Agent Guide

## Purpose

The communication server sends the emails and SMS the authorization server's events call for. It subscribes to the
authorization server's events Channel (Kafka, through the platform's messaging), maps each event it knows to one Email
or SMS Type, renders it from the tenant's Email and SMS Templates (platform Documents) with Jinjava, and delivers it
over SMTP or AWS SNS. It also serves the template admin API, the Welcome Resend and its part of the Tenant Setup. It
holds no account data and no database. The decisions and their trade-offs are in the root `docs/adr/0002` and
`docs/adr/0003`; the vocabulary is in `CONTEXT.md`; the events contract is the authorization server's,
`auth-server/docs/authorization-server-events.md`.

Main entry point: `src/main/kotlin/com/vauthenticator/communication/CommunicationServerApplication.kt`.

## Stack

- Spring Boot 4, Kotlin, Java 25, built on `vauthenticator-platform` (parent `platform/platform-parent`)
- Messaging: the platform's `MessageSubscription` on Kafka (`spring-boot-starter-kafka`, `spring.kafka.*`)
- Templates: platform Document storage (`document.*`), Jinjava
- Delivery: Spring Mail (SMTP), AWS SNS
- Admin API: Spring Security OAuth2 resource server, JWTs of the authorization server only
- Tests: JUnit 5, MockK, GreenMail, an embedded Kafka broker; no external infrastructure

## Package Map (`com.vauthenticator.communication`)

- `event`: `AuthorizationServerEvent`, `EventMessages` (the fixed mapping from event type to Email or SMS Type,
  required values checked; unknown types are not for this server), `AuthorizationServerEventHandler` (the Channel's
  `MessageHandler`: deadline check, dispatch, undeliverable → `PermanentFailure`), `JsonAuthorizationServerEventReader`
  (the JSON contract; unknown fields ignored)
- `message`: `Message` (`EMailMessage`, `SmsMessage`), the one email or SMS sent; `UndeliverableException`,
  `InvalidDestinationException`
- `welcome`: `WelcomeResend`, `AccountReader` and `RestClientAccountReader`, which reads the account from the
  authorization server as the client app `vauthenticator-communication-server` (client credentials,
  `spring.security.oauth2.client.registration.vauthenticator`, `communication.authorization-server.base-url`)
- `template`: `EMailType`, `SmsType` (path and required placeholders), `CommunicationDocumentType`,
  `TemplateRepository` and its Document adapter, `TemplateRenderer` (Jinjava)
- `email`: `SendEMail`, `NoReplyEMailConfiguration` (`no-reply.email.*`), `JavaMailEMailDelivery`
- `sms`: `SendSms`, `SnsSmsDelivery`
- `api`: `/api/email-template`, `/api/sms-template`, `/api/sign-up/welcome` (scope `admin:welcome`), `TemplatePermissions`
- `management`: the `tenant-setup` actuator endpoint and `DefaultTemplateSetUpJob`
- `config`: beans, the API security filter chain, the AWS clients

## Conventions For Changes

- A message is never delivered past its event's `validUntil`: the handler drops it and logs it as expired, it is not
  a dead letter. Use the injected `Clock`. An event type this server does not know is let go, never a dead letter:
  the authorization server publishes events for any server.
- Classify every failure: what can never succeed (an invalid request, a template not set up, a destination the
  provider refuses: `UndeliverableException`, `InvalidEventException`, `TemplateNotSetUpException`) becomes a
  `PermanentFailure` and goes to the dead letter at once; anything else is thrown as is and retried. A new delivery
  adapter maps its provider's "invalid destination" error to `InvalidDestinationException`, with a test.
- Never log a destination, an account value or anything of an event's `secret` part: codes and links carrying
  tickets. Name an event by id and its message by type only, and pass the id through `escapedForLog`.
- The events contract is the authorization server's (`auth-server/docs/authorization-server-events.md`): the reader
  tests read its examples from `auth-server/src/test/resources/authorization-server-events/`, so a change to it is a
  cross-project change. A new message for an event is a change to `EventMessages` only.
- Calls to the authorization server use the injected `RestClient.Builder` (root AGENTS.md, "HTTP clients") with the
  OAuth2 client interceptor; the token belongs to this server, not to the caller of the resend.
- Keep the storage layout and configuration keys of the authorization server it took them from: Document Types
  `email` and `sms`, paths `templates/<file>`, `no-reply.email.*`, the AWS credential switches and `aws.<client>.endpointOverride`.
  Operators copy their templates and settings over as they are.
- Browser pages call the template API cross-origin (the management UI): `communication.cors.allowed-origins` lists
  the origins allowed, on `/api/**` only; with none, no other origin can call it from a browser.
- The template API is JWT only and stateless. `TemplatePermissions` checks the use case's scope in the controller;
  an Administrator (`admin:full-access` scope or the `VAUTHENTICATOR_ADMIN` authority) passes. Cover a handler with a
  standalone MockMvc test including "no bearer JWT, even a session administrator → 401".
- The actuator, including `tenant-setup`, runs on the management port only (`management.server.port`), never exposed
  outside the cluster. Run this server's Tenant Setup before the authorization server's.

## Build And Test

From the repo root:

- `./mvnw test -pl communication-server -am`
- `./mvnw package -pl communication-server -am` builds `target/vauthenticator-communication.jar`

No test needs external infrastructure.

The image (`application.Dockerfile`, `mrflick72/vauthenticator-communication-k8s`) is built and pushed by the root
workflows `communication-server-build.yml` (every push: build, test, image) and `release.yml`, which also check it against the JDK floor with
the root `.github/scripts/check-jdk-floor.sh`, whose single floor covers every server image.
