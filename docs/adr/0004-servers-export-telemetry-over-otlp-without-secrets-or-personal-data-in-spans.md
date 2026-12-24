# The servers export telemetry over OTLP, with no secrets or personal data in spans and metrics

For issue [#70](https://github.com/mrFlick72/vauthenticator/issues/70).

One user action now crosses servers: a password reset starts in the authorization server, travels over Kafka and ends
as an email sent by the communication server. Nothing follows it from end to end. The decision is **both servers
produce traces, metrics and logs through Spring Boot's OpenTelemetry starter, wired in the platform, and export all
three over OTLP only when the adopter configures a collector**. Telemetry is a mechanism every server needs, so by
ADR 0001 it belongs to the platform, and the next server inherits it.

**A span or a metric says what kind of operation ran, never whose it was.** Spring's default HTTP spans carry the actual
path, and ours can hold a live Ticket (`/reset-password/{ticket}`: opening the page does not redeem it) or an email
(`/api/admin/accounts/{email}/email`), so anyone able to read traces could reset someone's password. Spans carry the
route template instead, on incoming and outgoing calls alike; SQL without its parameter values; Redis commands without
their keys; an email or SMS without its recipient or contents; an error as its type, without its message. The platform
enforces the rule for every server, and tests that look for a ticket and an email in the exported spans keep it. Logs
are exported as they are written: they already follow the servers' masking and escaping rules, and an adopter's log
collector reads the same lines today. To find one person's request, search the logs for them and follow the trace id.

A trace continues over a Channel, so the message sent for an event, its retries and its Dead Letter belong to the trace
of the request that caused it. The trace context is a message header, outside the event's JSON. Every outgoing call
has a span (PostgreSQL, Redis, the AWS SDK, SMTP, HTTP, Kafka); actuator requests and our own use cases have none.

Every request is traced by default, not Spring Boot's 10%, since an authentication server is mostly asked about one
person's failed login or missing email; the adopter can lower it, or sample in the collector. A caller's `traceparent`
is honoured, so an adopter's application can join its traces to ours. The Prometheus endpoint stays as it is.

The servers are configured with Spring Boot's own keys, as messaging is with `spring.kafka.*`; the charts render them
from one collector address.

**Considered options:**
- The OpenTelemetry Java agent in the images. It covers more libraries with no code, but it is configured apart from the
  servers, what it exports is outside our unit tests, and it is missing when a server runs from its jar or an IDE.
  Rejected: servers that handle passwords, tickets and MFA codes should decide in tested code what leaves the process.
- Only traces over OTLP, leaving metrics and logs to the adopter's tools. Rejected: we want one way out for all three.
- Export on by default. Rejected: a collector would become one more required component, and sending an authentication
  server's data elsewhere should be the adopter's choice.
- OTLP replacing Prometheus. Rejected: it would break existing scraping and the chart's autoscaling queries.
- Emails and usernames in spans, to search traces by person. Rejected: it puts personal data in a second system.

**Consequences:** the authorization server's Brave tracing bridge, which exported nothing, is replaced. PostgreSQL, the
AWS SDK, SMTP and the log export each need wiring of their own, and so will any new kind of outgoing call. An adopter
who attaches the Java agent as well records many operations twice. Collecting metrics both from Prometheus and over OTLP stores
them twice. A stranger's `traceparent` can keep their own requests out of the traces; an adopter who minds strips
the header at the ingress. The browser side, management-ui and the login pages, is not covered: it needs a collector
reachable from the internet, and is a story of its own.
