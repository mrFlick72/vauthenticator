# VAuthenticator Platform

The starting point of every VAuthenticator application:

- `vauthenticator-platform-parent`: build conventions and managed versions that `vauthenticator-platform` and every server inherit
- `vauthenticator-platform`: the shared mechanisms, starting with Document storage on S3 or the file system and messaging over Kafka
- `vauthenticator-otel-extension`: what the OpenTelemetry Java agent of the servers' images does beyond its defaults. No server depends on it: see [docs/telemetry.md](docs/telemetry.md)

## Using the platform

Inherit `vauthenticator-platform-parent` and add `vauthenticator-platform` (its version is managed by the parent):

```xml
<dependency>
    <groupId>com.vauthenticator</groupId>
    <artifactId>vauthenticator-platform</artifactId>
</dependency>
```

### Document storage

```yaml
document:
  engine: file-system    # or s3
  fs-base-path: dist     # file-system only
  bucket-name: my-bucket # s3 only
```

With `s3`, the server adds `software.amazon.awssdk:s3` and defines an `S3Client` bean. The platform then provides a
`DocumentRepository`; documents are stored under `<type>/<path>`, where the type is a name the server chooses. Any
missing or wrong setting stops the startup with a message naming the key.

### Messaging

A server sending or receiving messages adds `spring-boot-starter-kafka` and configures the broker under Spring Boot's
`spring.kafka.*` keys (TLS and SASL included). It sends with the `MessagePublisher` bean and receives a Channel by
declaring a `MessageSubscription` bean, which also needs `spring.kafka.consumer.group-id`:

```yaml
messaging:
  publish-timeout: 10s     # how long publish waits for the broker to accept a message
  retry:                   # a failed message is retried, then set aside on <channel>-dead-letter
    max-retries: 5
    initial-interval: 1s
    multiplier: 2.0
    max-interval: 10s
```

A handler throwing `PermanentFailure` sends the message to `<channel>-dead-letter` at once, without retries.

Build everything from the repo root with `./mvnw install`. See `AGENTS.md` and the root `docs/adr/0001`.
