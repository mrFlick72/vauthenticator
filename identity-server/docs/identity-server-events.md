# Identity server events: the events Channel contract

The identity server publishes facts about what happened in it on its own Channel, and keeps its contract (root
`docs/adr/0003`, platform glossary: a Channel's contract is kept by the server that publishes it). Any server may
subscribe and decide on its own what to do with each event. JSON examples, which this server's contract test publishes,
are in `src/test/resources/identity-server-events/`.

The authorization server publishes on a Channel of its own, with
[its own contract](../../auth-server/docs/authorization-server-events.md).

## The Channel

- Name: `identity-server-events` (`event.channel`), a Kafka topic of the same name
- Message key: the event `id`
- Payload: one JSON object, UTF-8
- Headers: `traceparent` ([W3C Trace Context](https://www.w3.org/TR/trace-context/)) when the server's telemetry is on,
  so a subscriber can continue the trace of the request that caused the event. It is not part of the event: a subscriber
  may ignore it, and must accept an event without it

An event joins the Channel deliberately, its payload designed: once published it is a promise to every subscriber.
Adding a field or an event type is safe, since subscribers ignore what they do not know; removing or renaming one is a
breaking change for every subscriber, with an upgrade note.

## The event

| Field        | Required | Meaning                                                                                |
|--------------|----------|----------------------------------------------------------------------------------------|
| `id`         | yes      | unique per event; logs and the dead letter name the event by it                        |
| `type`       | yes      | the event type (below)                                                                 |
| `occurredAt` | yes      | ISO-8601 instant                                                                       |
| `principal`  | yes      | the account it happened to (its username, which is its email)                          |
| `clientId`   | no       | the client app it happened through; absent when there is none                          |
| `data`       | yes      | the public fact: always the account holder's values under `account`, then the type's   |
| `secret`     | per type | what must be proven (a link carrying a Ticket)                                         |

**The `secret` part is fenced.** A subscriber may only deliver it to the account holder: it never stores it, logs it
or passes it on. An audit trail keeps the event without it. The Channel is protected as a whole (TLS, SASL, per-server
ACLs, short retention, its dead-letter topic included), because every subscriber reads the secret part.

`data.account` carries the account holder's values, so a subscriber needs no account data of its own: `username`,
`email`, `firstName`, `lastName`, `birthDate` (ISO-8601 date), `phone`, `locale` (language tag), `enabled` (boolean)
and `authorities` (list of strings). A value the account does not have is absent. Never the password.

## Types

| Type                               | Published when                                           | `data`, besides `account`                | `secret`                |
|------------------------------------|----------------------------------------------------------|------------------------------------------|-------------------------|
| `AccountSignedUp`                  | an account signs up, the first Administrator included    | —                                        | —                       |
| `EmailVerificationChallengeIssued` | an account with an unverified email is asked to verify it | `validUntil`                             | `verificationEMailLink` |
| `ResetPasswordChallengeIssued`     | a password reset is asked for an existing account        | `validUntil`                             | `resetPasswordLink`     |

`validUntil` is the ISO-8601 instant at which the Ticket's lifetime ends. A challenge is worth acting on only until
then: past it its link no longer works.

## Delivery

A subscriber must expect that:

- an event may arrive even though the call that caused it failed
- an event may arrive twice
- events arrive in any order, a signup and its verification challenge included: each is keyed by its own id
