# The servers export telemetry through the OpenTelemetry Java agent, with no secrets or personal data in spans

For issue [#70](https://github.com/mrFlick72/vauthenticator/issues/70).

One user action crosses servers: a password reset starts in the authorization server, travels over Kafka and ends as an
email sent by the communication server. Nothing follows it from end to end. The decision is **the servers' images carry
the plain OpenTelemetry Java agent, switched off until the adopter configures a collector, and an extension of it in the
platform adds the little it does not do for us**. The servers' own code and configuration know nothing of telemetry.

**A span says what kind of operation ran, never whose it was.** The agent's HTTP spans carry the actual path, and ours
can hold a live Ticket (`/reset-password/{ticket}`: opening the page does not redeem it) or an email
(`/api/admin/accounts/{email}/email`), so anyone able to read traces could reset someone's password; its Redis spans
carry the key, which can hold a session id. The extension exports only the attributes on a list: the route instead of
the path, SQL with its placeholders, Redis commands without their keys, an error as its type. It also leaves the
actuator untraced. Logs are exported as they are written: they already follow the servers' masking and escaping rules.
To find one person's request, search the logs for them and follow the trace id.

Every request is traced by default, since an authentication server is mostly asked about one person's failed login or
missing email. A caller's `traceparent` is honoured. The Prometheus endpoint stays.

**Considered options:**
- Spring Boot's OpenTelemetry starter, wired in the platform. Built first and set aside: the actuator, PostgreSQL, the
  AWS SDK, SMTP and the log export each needed wiring of their own, in the platform and in the servers. The agent does
  nearly all of it with none. In exchange, a server started from its jar or an IDE has no telemetry unless the agent is
  added to the command, and our Maven tests cover the extension, not the agent.
- The agent without an extension. Rejected: it exports tickets, emails and session ids, and has no setting against it.
- Export on by default. Rejected: a collector would become one more required component, and sending an authentication
  server's data elsewhere should be the adopter's choice.

**Consequences:** the authorization server's Brave tracing bridge, which exported nothing, is removed. With the agent on, a server takes about
twice as long to start and more memory, so the charts have a startup probe. Spring Boot's own Redis observation takes
the place of the agent's, so it is excluded when the agent is on, and its `lettuce_*` metrics are then missing from
Prometheus. A new version of the agent can rename attributes: they stay inside until someone adds them to the list. The
browser side, management-ui and the login pages, is not covered: it needs a collector reachable from the internet, and
is a story of its own.
