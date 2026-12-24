# Telemetry

The authorization server and the communication server can send their traces, metrics and logs to an OpenTelemetry
collector, over OTLP/HTTP. Nothing is sent until a collector is configured. Root `docs/adr/0004` has the reasons.

## Configuration

With the Helm charts, set `application.telemetry` in both (`helm-charts/charts/README.md`, "Telemetry"). Without them,
give both servers Spring Boot's own keys:

```yaml
management:
  opentelemetry:
    resource-attributes:
      "[service.instance.id]": ${HOSTNAME}   # tells the replicas apart
    tracing:
      export:
        otlp:
          endpoint: http://otel-collector:4318/v1/traces
          headers:                           # only if the collector asks for credentials, here and below
            Authorization: ${OTLP_AUTHORIZATION}
    logging:
      export:
        otlp:
          endpoint: http://otel-collector:4318/v1/logs
  otlp:
    metrics:
      export:
        url: http://otel-collector:4318/v1/metrics
  tracing:
    sampling:
      probability: 1.0                       # default: every request
```

Each of the three is sent only if its own address is set. When the collector is down the servers keep working and log a
warning. The local environment sends everything to a Grafana (`auth-server/local/readme.md`).

## What a trace shows

A trace starts at a request and goes on over Kafka, so a password reset is one trace, from the request to the email. It
has a span for each query, Redis command, AWS call, email sent, HTTP call and Kafka message. A request that arrives with
a `traceparent` header joins its caller's trace, and follows the caller's choice on sampling.

Not traced: the actuator, the download of the authorization server's public keys, and the browser side. An endpoint
Spring Security answers itself, such as `/oauth2/token`, shows as its HTTP method only, without its path.

## What is never sent

Spans and metrics say what kind of operation ran, never whose it was: route templates instead of paths, SQL without its
values, Redis commands without their keys, no recipients, errors as their type only. The platform drops any other span
attribute before it leaves the server.

**Logs are sent as they are written, and can name a user.** To find one person's request, search the logs for them and
follow the trace id on the line.

## Metrics

`/actuator/prometheus` stays as it is. Collecting metrics from both stores them twice, and the names differ:
`http_server_requests_seconds` from Prometheus, `http_server_requests_milliseconds` in a Prometheus store fed over OTLP.
