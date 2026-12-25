# Telemetry

The images of the authorization server and the communication server carry the
[OpenTelemetry Java agent](https://opentelemetry.io/docs/zero-code/java/agent/), which sends their traces, metrics and
logs to an OpenTelemetry collector. It is off until you configure one. Root `docs/adr/0004` has the reasons.

## Configuration

With the Helm charts, set `application.telemetry` in both (`helm-charts/charts/README.md`, "Telemetry"). Without them,
set the agent's own [environment variables](https://opentelemetry.io/docs/zero-code/java/agent/configuration/) on both containers:

| Variable | Value |
| --- | --- |
| `OTEL_JAVAAGENT_ENABLED` | `true`: the images set `false` |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | the collector's base address over HTTP, e.g. `http://otel-collector:4318` |
| `OTEL_EXPORTER_OTLP_HEADERS` | only if the collector asks for credentials, e.g. `Authorization=Bearer <token>`. The agent decodes the value like a URL: write `+` as `%2B`, `%` as `%25` and `,` as `%2C` |
| `SPRING_AUTOCONFIGURE_EXCLUDE` | authorization server only, for its Redis spans: `org.springframework.boot.data.redis.autoconfigure.observation.LettuceObservationAutoConfiguration` |

The images already set the service names and the extension described below. When the collector is down the servers keep
working and log a warning. A server takes about twice as long to start with the agent on.

A server started from its jar needs the agent on its command line: see `auth-server/local/readme.md`.

## What a trace shows

A trace starts at a request and goes on over Kafka, so a password reset is one trace, from the request to the email. It
has a span for each query, Redis command, AWS call, email sent, HTTP call and Kafka message. A request that arrives with
a `traceparent` header joins its caller's trace, and follows the caller's choice on sampling.

Not traced: the actuator, and the browser side. An endpoint Spring Security answers itself, such as `/oauth2/token`,
shows as `POST /*`, without its path.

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
attributes, `UntracedActuatorSampler` leaves the actuator out. The Maven build copies the agent and the extension to
each server's `target/otel`, and the image takes them from there.
