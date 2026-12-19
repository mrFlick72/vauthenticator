# The communication server is a separate server fed by Communication Requests on Kafka

Status: superseded by ADR 0003 for Communication Requests; the rest stands.

Email and SMS leave the authorization server for a new **communication server** (`communication-server/`),
built on the platform (ADR 0001). The decision is **the authorization server publishes self-contained
Communication Requests on Kafka, through a messaging port in the platform, and never learns whether they
were delivered**. The communication server owns everything about how a message looks and is sent: the
Email Templates and SMS Templates (its own Documents, in its own storage location), their Default Templates
and its own Tenant Setup, the sender address and subjects, rendering and delivery (SMTP, SNS), and the
`/api/email-template` and `/api/sms-template` admin API, which accepts the authorization server's JWTs only
and keeps the existing scopes.

A Communication Request carries everything needed to render and deliver it — type, destination, locale,
Placeholder values (links included: only the authorization server knows its front-channel URL and the
Ticket), a unique id, and a deadline taken from the lifetime of the code or Ticket it carries — so the
communication server holds no account data. Past its deadline a request is dropped, never delivered.
Delivery is retried in place with backoff, then the request is parked on a dead-letter topic; a request
that can never be delivered (its template is not set up, its destination is invalid) is parked at once, so it
never delays the requests behind it. The account holder's remedy is to ask again. Secrets in Placeholder
values are protected by the channel, not encrypted: Kafka runs with TLS, SASL and per-server ACLs (the
authorization server only writes the requests topic; the communication server reads it and writes only its
dead-letter topic) and short retention, the dead-letter topic included. The chart creates both topics, since a
secured broker does not create them on first use, and its default Kafka ships secured. The messaging port is a platform mechanism every future server can use; Kafka is its only adapter
and ships by default in the chart, the local compose stack and e2e.

**Considered options:**
- Synchronous HTTP from the authorization server. Rejected: it keeps the authorization server coupled to
  the communication server's availability on the login path.
- Redis Streams, already a required dependency. Rejected as the default in favour of Kafka; the port leaves
  room for it as a second adapter if small installs ask.
- Sending only a username, or keeping a copy of accounts in the communication server. Rejected: a
  synchronous call back on every message, or a second store of personal data.
- Encrypting secret Placeholder values end to end. Rejected for now: codes and Tickets are short-lived, and
  key distribution would bring back the key management KMS was made optional to avoid.
- A transitional in-process mode or a staged rollout. Rejected: intermediate states are throwaway code; the
  move ships whole in one release.

**Consequences:** Kafka is a required component of every installation. Upgrading needs a copy of the
existing `email/` and `sms/` Documents into the communication server's storage, the `no-reply` sender and
subject keys moved to its config, its Tenant Setup run on new tenants, and management-ui configured with
its base URL. The communication server is stateless for now; a delivery log and idempotent delivery by
request id are follow-ups.
