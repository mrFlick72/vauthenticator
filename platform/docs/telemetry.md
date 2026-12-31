# Telemetry

The images of the authorization server, the communication server and the identity server carry the
[OpenTelemetry Java agent](https://opentelemetry.io/docs/zero-code/java/agent/), which sends their traces, metrics and
logs to an OpenTelemetry collector. It is off until you configure one. Root `docs/adr/0004` has the reasons.

## Configuration

With the Helm charts, set `application.telemetry` in the chart of each (`helm-charts/charts/README.md`, "Telemetry"). Without them,
set the agent's own [environment variables](https://opentelemetry.io/docs/zero-code/java/agent/configuration/) on each container:

| Variable | Value |
| --- | --- |
| `OTEL_JAVAAGENT_ENABLED` | `true`: the images set `false` |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | the collector's base address over HTTP, e.g. `http://otel-collector:4318` |
| `OTEL_EXPORTER_OTLP_HEADERS` | only if the collector asks for credentials, e.g. `Authorization=Bearer <token>`. The agent decodes the value like a URL: write `+` as `%2B`, `%` as `%25` and `,` as `%2C` |
| `SPRING_AUTOCONFIGURE_EXCLUDE` | authorization server and identity server only, for their Redis spans: `org.springframework.boot.data.redis.autoconfigure.observation.LettuceObservationAutoConfiguration` |

The images already set the service names and the extension described below. When the collector is down the servers keep
working and log a warning. A server takes about twice as long to start with the agent on.

A server started from its jar needs the agent on its command line: see `auth-server/local/readme.md`.

## What a trace shows

A trace starts at a request and goes on over Kafka, so a password reset is one trace, from the request to the email. It
has a span for each query, Redis command, AWS call, email sent, HTTP call and Kafka message. A request that arrives with
a `traceparent` header joins its caller's trace, and follows the caller's choice on sampling.
A `baggage` header is ignored and never passed on, unless you set `OTEL_PROPAGATORS` to include it.

Not traced: the actuator. An endpoint Spring Security answers itself, such as `/oauth2/token`,
shows as `POST /*`, without its path.

## The pages in the browser

management-ui and the authorization server's pages (login, MFA, sign-up, password reset, errors), customized ones included,
can report what never reaches a server: a crash, a script that did not load, a call without an answer. They also report page loads,
clicks and API calls. Each page opened is one trace: the page is the root, its load, clicks, errors and calls are below it, and each
call goes on in the server. Root `docs/adr/0005` has the reasons.

With the Helm charts, set `application.browserTelemetry` in both `vauthenticator` and `management-ui`: each frontend has its own
switch and rate. Without them:

| Authorization server key | management-ui container variable | Value |
| --- | --- | --- |
| `browser-telemetry.collector-url` | `TELEMETRY_COLLECTOR_URL` | the collector's public base address, e.g. `https://collector.example.com`. Empty, the default, means off: no page loads the script |
| `browser-telemetry.sampling-rate` | `TELEMETRY_SAMPLING_RATE` | share of traces to send, 0 to 1, default 1. Keep it equal to the server's: the server follows the browser. Uncaught errors are always sent |
| `browser-telemetry.visit-domain` | `TELEMETRY_VISIT_DOMAIN` | turns on the visit id, which traces have as `session.id`: the domain both share, e.g. `example.com`, the same in both. Empty, the default, means off. See "Following a visit" |
| `browser-telemetry.ingest-key` | `TELEMETRY_INGEST_KEY` | the Ingest Key, sent as `Authorization: Bearer <key>`: letters, digits, `-` and `_`. Empty, the default, sends no header. See "The Ingest Key" |

The collector is reached by every visitor's browser, so:

- it must accept OTLP over HTTP with JSON, and answer CORS requests from the authorization server's and management-ui's addresses
- anyone can send false data to it, and no setting prevents that: put a rate limit and a body size limit in front of it,
  and keep it apart from the one the servers use. An Ingest Key refuses senders that never looked at a page
- if it lets only known span names through, it must accept `page <name>`, the root of every trace, besides those in
  `platform/platform-browser-telemetry/README.md`
- it sees the visitors' IP addresses, as any web server does: a privacy notice or consent is yours to decide

What is sent holds no address, text or error message, and no visitor id unless you turn on the one below:
`platform/platform-browser-telemetry/README.md` has the list. A crash of a customized page that has an error boundary of
its own is reported only if the boundary calls `reportError(error)`.

An error has code positions, such as `login_bundle.js:125:19663`. Each release has `vauthenticator-source-maps-<version>.zip`
attached, which turns them into source lines (same README). Take the version on the record, with one exception: a tenant
keeps the Default Pages its Tenant Setup wrote, so after an upgrade the `*_bundle.js` positions belong to the release that
wrote them. The maps of another release give wrong lines without any warning. A page you customized needs your own maps.

### The Ingest Key

With `ingest-key` set, the pages send `Authorization: Bearer <key>`, and the collector, or a gateway in front of it, can
refuse what comes without it. **It is not a secret**: it is in the HTML of the login page, so it stops scanners and scripts
that never looked at your pages, and nobody else. Keep the limits above, and never use a value that opens anything else.

With the OpenTelemetry Collector:

```yaml
extensions:
  bearertokenauth:
    tokens: [my-ingest-key]
receivers:
  otlp:
    protocols:
      http:
        endpoint: 0.0.0.0:4318
        auth:
          authenticator: bearertokenauth
        cors:
          allowed_origins: [https://auth.example.com, https://admin.example.com]
          allowed_headers: [Authorization, Content-Type]
service:
  extensions: [bearertokenauth]
```

- **CORS:** list both headers. The list replaces the collector's own, and without `Content-Type` in it browsers send nothing.
- **Turning it on:** first allow the header in `cors`, then set the key in the authorization server and management-ui, and
  only then ask for it with `auth`. In another order the pages' telemetry is lost in between.
- **Replacing it:** add the new key to `tokens`, set it in both frontends, and remove the old one a day later. A page left open
  for longer loses its telemetry until it is loaded again; nothing else breaks.
- **A gateway that checks it** must let `OPTIONS` requests through without the key: browsers cannot send it there.

### Following a visit

Redirects and form submissions, most of a login, cannot carry a `traceparent`: each starts a trace of its own. With
`visit-domain` set, one id ties them together. The script keeps a random value in the cookie `vauthenticator_visit`, the
browser sends it to both sites, and the pages and the servers record it as `session.id`. Neither server
needs more than its own telemetry on.

To see a whole login or password reset, take the `session.id` from any of its spans and search for it. In Grafana Tempo:

```
{ span.session.id = "0123456789abcdef0123456789abcdef" }
```

It finds every trace with a span that has the id, the Kafka messages and emails those requests caused included.

- **Domain:** the authorization server and management-ui must both be under it: `example.com` for `auth.example.com` and
  `admin.example.com`. With a wrong one the browser refuses the cookie and no id is recorded.
- **Cookie:** it lasts 30 minutes from its creation, and the browser sends it to every site under the domain.
- **Privacy:** the id is random and no span holds an account. But a log line can name a user and has a trace id, so whoever
  reads logs and traces can tell whose visit it was. Any consent or privacy notice is yours to decide.
- **Collector:** one that lets only known attributes through must also let `session.id` through on the browser's spans.
- **Missing steps:** the first request of a visit that starts on a page of the authorization server has no id, a visit
  longer than 30 minutes has a second one, and a sampling rate below 1 leaves traces out. Where a browser's spans do not
  arrive, for example because of an ad blocker, the search can miss calls to another site.
- **Trust:** anyone can send a made-up id, also where the setting is off. It helps an investigation, it proves nothing.

## What is never sent

Spans say what kind of operation ran, never whose it was: routes instead of paths, SQL without its values, Redis
commands without their keys, no recipients, errors as their type only. The extension drops any other attribute before it leaves the
server.

**Logs are sent as they are written, and can name a user.** To find one person's request, search the logs for them and
follow the trace id on the line.

## Metrics

`/actuator/prometheus` stays, but without its `lettuce_*` metrics while the agent is on. The agent's metrics have names
of their own: `http_server_request_duration_seconds` where Prometheus has `http_server_requests_seconds`.

## The extension

`platform/platform-otel-extension` is all the telemetry code there is: `SafeSpanExporter` holds the list of exported
attributes, `UntracedActuatorSampler` leaves the actuator out, `Visit` records the visit id, and
`VAuthenticatorAgentExtension` puts them in place and lets only `traceparent` through. The Maven build copies the agent
and the extension to each server's `target/otel`, and the image takes them from there.
