# Events

## Abstract

VAuthenticator raises in-process events for what happens to accounts: logins (password and MFA checks), signup,
password change and reset, password lifecycle actions, the Failed-Login Lock and MFA device revocation. Consumers
react to them inside the auth-server, and the same pipeline is the base for auditing. A **Login Event** is defined in
[CONTEXT.md](../CONTEXT.md); the decisions about the request context are in
[ADR 0016](adr/0016-events-carry-request-context-captured-centrally-with-a-hashed-session-id.md).

## Pipeline

1. A domain flow dispatches a `VAuthenticatorEvent` through an `EventsDispatcher`. Spring Security authentication
   events (password login, `MfaSuccessEvent` / `MfaFailureEvent`, change-password events) are wrapped as a
   `VAuthenticatorAuthEvent` by `SpringEventEventsDispatcher`.
2. The collector, the platform's `ConsumingEventsCollector` declared in `EventsConfig`, receives every `VAuthenticatorEvent` and passes it to each `EventConsumer` whose
   `handleable` accepts it.
3. Consumers today: the logger, the password history kept on signup, reset and change, the verification challenge
   issued on signup, and `ChannelPublishingEventConsumer`, which publishes some events to other servers (below).

The pipeline itself comes from the platform (`com.vauthenticator.platform.events`): the abstract `VAuthenticatorEvent` (principal,
client id, timestamp, payload, request context), `RequestContext`, the generic dispatcher/collector/consumer contracts,
the publishing dispatcher, the consumer loop (`ConsumingEventsCollector`), the event logger (`LoggingEventConsumer`) and
`EventConsumerConfig` (`event.consumer.enable.*`). The auth-server keeps its own events: each one extends the platform's `VAuthenticatorEvent` directly, takes the
account (`Email`) and the client app (`ClientAppId`) typed in its constructor and hands their values to the platform as
principal and client id. It uses the platform contracts directly, as `EventsDispatcher<VAuthenticatorEvent>` and
`EventConsumer<VAuthenticatorEvent>`, and declares the platform's `ConsumingEventsCollector` as its collector: it listens for
`VAuthenticatorEvent` only, so it receives no other application event; the dispatcher is the platform's
`PublishingEventsDispatcher<VAuthenticatorEvent>` and the event logger the platform's
`LoggingEventConsumer<VAuthenticatorEvent>`. `SpringEventEventsDispatcher` is not a dispatcher bean: it listens for the
Spring Security authentication events and hands them to that dispatcher.
`Password` is a `SensitivePayload`, so the logger never writes it; so are the payloads that carry a secret or the
account holder's values (`SignedUpAccount`, `EmailVerificationChallenge`, `ResetPasswordChallenge`,
`IssuedMfaChallenge`), which the logger writes as their type only.

Everything runs synchronously, on the thread that raised the event.

## Published events

`ChannelPublishingEventConsumer` publishes the events on its list to the events Channel, `authorization-server-events`
(`event.channel`), for other servers to react to (root `docs/adr/0003`): `SignUpEvent` as `AccountSignedUp`, and the
Challenge Issued events `EmailVerificationChallengeIssuedEvent`, `ResetPasswordChallengeIssuedEvent` and
`MfaChallengeIssuedEvent`. The contract is [authorization-server-events.md](authorization-server-events.md). It runs
for every event, unlike the consumers switched on by `event.consumer.enable.*`, after the consumers that keep this
server's own state; a publish the broker refuses fails the use case, so the account holder can ask again. Another
event joins the list deliberately, with its published payload designed.

## What an event carries

| Field | Content |
|---|---|
| user | the account's username (for an authentication event, the username that was tried) |
| client app | the client app the action is for; none (`ClientAppId.empty()`) when a person acts without one; the System Client for actions the server starts itself, such as the password lifecycle job |
| timestamp | when the event was created |
| payload | what happened, per event type |
| request context | IP address, user agent and session reference of the request the event was created in; empty when there is no request, as for the password lifecycle job |

- **IP address**: `request.remoteAddr`. Deployments set `server.forward-headers-strategy: framework`, so behind an
  ingress this is the client address taken from `X-Forwarded-For` (its leftmost value). It is only as trustworthy as
  the ingress: one that appends to a client-sent `X-Forwarded-For` instead of overwriting it lets the client choose it.
- **User agent**: the raw `User-Agent` header, as sent by the client.
- **Session reference**: the SHA-256 hex of the session id, or empty when the request has no session. The session id
  itself is never put on an event.

### Session reference across a login

The session id changes when the password is proven (Spring Security session fixation protection), so one sign-in
carries two references:

| Event | Session reference |
|---|---|
| failed password attempts | the pre-login one, or none if no session existed yet |
| `AuthenticationSuccessEvent` | the pre-login one |
| `InteractiveAuthenticationSuccessEvent` | the post-login one |
| MFA passed or failed | the post-login one |

A consumer that groups a sign-in links the password check to the MFA check through
`InteractiveAuthenticationSuccessEvent`. Failed attempts before it can only be related by user, client app and time.

A wrong password that reaches the Failed-Login Lock threshold gives two events, `FailedLoginLockAppliedEvent` first and
then `AuthenticationFailureBadCredentialsEvent`: the lock is part of the password check, and Spring publishes the failed
login once the check has answered.

## Authentication events forwarded

`SpringEventEventsDispatcher` forwards every Spring authentication event, not only **Login Events**: each successful
password login appears twice (`AuthenticationSuccessEvent` and `InteractiveAuthenticationSuccessEvent`), and
change-password events are forwarded too. A consumer that needs only Login Events filters on the payload class.

Without a resolvable client app (request `client_id` parameter or the saved authorization request in the session),
only a username/password authentication is forwarded, with no client app: a direct `/login`, the MFA and
change-password events that carry the same token, and a logout (`LogoutSuccessEvent`, which ends the session a login
history pairs it with; a logout with a client app was already forwarded). Any other authentication without a client app, such as a bearer
token on an API call, is not forwarded, so API traffic is not recorded as logins.

With a client app, an OAuth2 request refused by an authentication provider (a wrong client secret, an invalid grant, a
refused consent or logout) is forwarded once, as an `AuthenticationFailureProviderNotFoundEvent` holding the OAuth2
exception. An authorization request refused for its parameters, such as an unknown redirect URI, publishes nothing.

## Logger consumer

The platform's `LoggingEventConsumer` writes one log entry per event, including the request context. It is enabled with
`event.consumer.enable.logger-event-consumer: true` (Helm: `events.enableLoggerConsumer`, off by default).

- The username (for a failed login, whatever was typed), the client id, the user agent and the IP address are
  client-controlled. The logger writes them through `escapedForLog()` (the platform `com.vauthenticator.platform.extensions`, `LogExt.kt`): a backslash is doubled
  and control characters (CR, LF, NEL, ESC, ...), Unicode line and paragraph separators and format characters (bidi
  overrides, zero-width characters) are written as escapes. The user agent and the IP address are first truncated to
  512 characters, never in the middle of a character. `LocalPasswordChecker` logs the typed username the same way.
- An authentication payload is written as its event type, plus the exception type for a failure (for example
  `AuthenticationFailureBadCredentialsEvent(BadCredentialsException)`), never as its text, which holds the typed
  username and the raw session id.
- The encoded password carried by signup, password change and password reset events is written as `Password(*****)`.
- A missing client app is written as `none`.

IP address and user agent are personal data: whoever enables the logger, or adds a consumer, owns the retention of
what it writes.
