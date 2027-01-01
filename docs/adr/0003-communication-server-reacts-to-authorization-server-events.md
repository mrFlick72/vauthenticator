# The communication server reacts to the authorization server's events

Status: amended by ADR 0006 for the account events, now published by the identity server on a Channel of its own, and for where
the Welcome Resend reads the account; the rest stands.

For issue [#493](https://github.com/mrFlick72/vauthenticator/issues/493).

Supersedes ADR 0002's Communication Requests; the rest of 0002 (Kafka through the platform's messaging port, the
communication server owning templates, rendering and delivery, retries and dead letters) stands.

The authorization server no longer asks for emails or SMS. The decision is **the authorization server publishes facts
on its own events Channel, `authorization-server-events`, whose contract it keeps, and the communication server
subscribes and decides on its own which message each fact calls for**. A use case that issues a challenge says so —
`EmailVerificationChallengeIssued`, `ResetPasswordChallengeIssued`, `MfaChallengeIssued` (with its MFA Method and MFA
Channel) — and a sign-up publishes `AccountSignedUp`; none of them names an email or an SMS, so choosing email or SMS
for an MFA code moves to the communication server. We want facts, not operations, because the same stream will feed an
audit trail, and later every server's auditable events: "mail sent" would be false in an audit log whenever delivery
fails.

Each fact is its own in-process event, dispatched by the use case with everything its public form needs (`SignUpEvent`
is enriched with the registered account's profile, its password staying a `SensitivePayload` that is never published);
one event consumer maps the events on an explicit list to the Channel's JSON and does no lookups. A published event is a
versioned promise to every subscriber, so events are added to the list deliberately, each payload designed; this change
publishes only the four above. Each event is self-contained, so the communication server still holds no account data.
What must be proven — the MFA code, the link carrying a Ticket — travels in a separate, named `secret` part of the
event: a subscriber may only deliver it, never store or log it; the audit trail keeps the event without it. The Channel
keeps 0002's protections (TLS, SASL, per-server ACLs, short retention, its dead-letter topic included), since every
subscriber reads the secret part. The communication server maps each event it knows to an Email or SMS Type in code,
ignores every other event, and keeps 0002's deadline and dead-letter rules for the message it sends.

The one exception to self-contained events is the **Welcome Resend**: `PUT /api/sign-up/welcome` leaves the
authorization server and moves, with the same `{ email }` contract and scope, to the communication server, which reads
the account (names included, added to `GET /api/admin/accounts/{email}/email`) from the authorization server as the M2M
client app `vauthenticator-communication-server`, holding only the read-account scope; the authorization server's Tenant
Setup creates it, its secret configured like the other tenant-setup values. A manual resend is rare and off the login
path, so the synchronous call 0002 rejected is acceptable here.

**Considered options:**
- Keep the communication server's request Channel and translate events into requests (in the communication server or a
  relay). Rejected: a second contract that only the authorization server would use.
- Publish both events and keep the request Channel for future servers. Rejected: twice the contract for a producer that
  does not exist.
- Keep secrets out of events and have the communication server fetch codes and links. Rejected: a synchronous call on
  the login path. A second, locked-down Channel for secrets joined by event id was rejected as two topics and a join for
  subscribers we trust anyway.
- Publish every existing event now. Rejected: several payloads (Spring authentication events, encoded passwords) are not
  contract material; the audit trail story designs them.
- The communication server remembering each sign-up to resend welcomes. Rejected: a second store of personal data.
- A transition release reading both Channels. Rejected, as in 0002: throwaway code.

**Consequences:** the Channel rule of the platform changes: a Channel's contract is kept by the server that publishes it.
The `communication-requests` topic and its dead-letter topic go away before any release carried them (both came in
0.11, still in development), so no installation has messages left on them. The communication server reads its Channel from the earliest offset, so events
published before it first starts are not lost, and the deadline keeps late codes and links from being delivered. The
welcome endpoint leaves the authorization server, whose `admin:welcome` scope stays, since it still issues the tokens
the communication server checks; existing installations create the client app themselves (their tenant setup is not
run again) and configure its secret on both servers and the authorization server's URL in the communication server.
