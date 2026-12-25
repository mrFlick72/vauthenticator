# Authorization server events: the events Channel contract

The authorization server publishes facts about what happened in it on its own Channel, and keeps its contract
(root `docs/adr/0003`, platform glossary: a Channel's contract is kept by the server that publishes it). Any server
may subscribe and decide on its own what to do with each event: the communication server sends an email or SMS for
the ones it knows. JSON examples, which this server's contract test publishes and the communication server's tests
read, are in `src/test/resources/authorization-server-events/`.

## The Channel

- Name: `authorization-server-events` (`event.channel`), a Kafka topic of the same name
- Message key: the event `id`
- Payload: one JSON object, UTF-8
- Headers: `traceparent` ([W3C Trace Context](https://www.w3.org/TR/trace-context/)), so a subscriber can continue the
  trace of the request that caused the event. It is not part of the event: a subscriber may ignore it, and must accept an
  event without it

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
| `secret`     | per type | what must be proven (a code, a link carrying a Ticket)                                 |

**The `secret` part is fenced.** A subscriber may only deliver it to the account holder: it never stores it, logs it
or passes it on. An audit trail keeps the event without it. The Channel is protected as a whole (TLS, SASL, per-server
ACLs, short retention, its dead-letter topic included), because every subscriber reads the secret part.

`data.account` carries the account holder's values, so a subscriber needs no account data of its own: `username`,
`email`, `firstName`, `lastName`, `birthDate` (ISO-8601 date), `phone`, `locale` (language tag), `enabled` (boolean)
and `authorities` (list of strings). A value the account does not have is absent. Never the password.

## Types

| Type                               | Published when                                    | `data`, besides `account`                                     | `secret`                |
|------------------------------------|---------------------------------------------------|---------------------------------------------------------------|-------------------------|
| `AccountSignedUp`                  | an account signs up (the tenant setup's included) | —                                                             | —                       |
| `EmailVerificationChallengeIssued` | an account with an unverified email is asked to verify it | `validUntil`: the lifetime of its Ticket              | `verificationEMailLink` |
| `ResetPasswordChallengeIssued`     | a password reset is asked for an existing account | `validUntil`: the lifetime of its Ticket                      | `resetPasswordLink`     |
| `MfaChallengeIssued`               | an MFA code is issued for a device                | `mfaMethod` (`EMAIL_MFA_METHOD` or `SMS_MFA_METHOD`), `mfaChannel` (the email address or phone number the code is for), `validUntil`: the lifetime of the code | `mfaCode` |

A challenge is worth acting on only until `validUntil`: past it its link or code no longer works.

## What the communication server does with them

It maps each type above to one Email or SMS Type in code (`communication-server/README.md`) and ignores any other
type. It renders the template with `data.account` and the `secret` values; for `MfaChallengeIssued` it sends an email
or an SMS as `mfaMethod` says, to `mfaChannel`, which its template sees as `email` or `phone`.
