# VAuthenticator Platform Agent Guide

## Purpose

The platform is the starting point of every VAuthenticator application: the mechanisms more than one server needs, in one jar,
plus the parent POM every server inherits. The decision and its trade-offs are in the root `docs/adr/0001`; the
vocabulary is in `CONTEXT.md`.

## Modules

- `vauthenticator-platform-parent`: parent of `vauthenticator-platform` and of every server. It decides how a module is built (Kotlin baseline,
  `kotlin-maven-plugin` with the Spring allopen plugin, `src/main/kotlin` and `src/test/kotlin`) and which versions it
  uses (`dependencyManagement`: the AWS SDK BOM, MockK, ArchUnit, `vauthenticator-platform`). It never decides what a server contains:
  web, security, Thymeleaf, Node and `spring-boot-maven-plugin` stay in the server's own POM.
- `vauthenticator-platform`: the shared mechanisms, one package per feature under `com.vauthenticator.platform`:
  - `document`: Document storage (`domain`: `Document`, `DocumentRepository`, `DocumentNotFoundException` (both engines report a missing Document with it); `adapter`: `S3DocumentRepository`,
    `FileSystemDocumentRepository`; `autoconfigure`: `DocumentAutoConfiguration`, `DocumentProperties`)
  - `cache`: `CacheOperation` and its Redis implementation `RedisCacheOperation` (one hash per key, a TTL per region,
    `evictAll` by region prefix), `CacheContentConverter`. Spring Data Redis is `optional`: the server brings it and its
    `RedisTemplate`. The regions themselves (which data is cached, `vauthenticator.cache.<region>.*`) and the
    evict-on-write rule stay in the server (auth-server `CacheConfig`, ADR 0012)
  - `events`: the in-process event pipeline: the abstract `VAuthenticatorEvent` (principal, client id, timestamp,
    payload, `RequestContext`) every server's events extend, the `EventsDispatcher`/`EventsCollector`/`EventConsumer`
    contracts generic on the event type, `PublishingEventsDispatcher` (publishes as a Spring application event), the collector
    `ConsumingEventsCollector` (the `@EventListener` of the pipeline: it receives every `VAuthenticatorEvent` and no other
    application event, whatever event type it is bound to), `LoggingEventConsumer` (switched on by `event.consumer.enable.logger-event-consumer`;
    escapes every client-controlled value, logs a `SensitivePayload` and a Spring Security authentication event as their
    type only), `EventConsumerConfig` and `RequestContext` (IP, user agent, SHA-256 session reference, never the session
    id: auth-server ADR 0016). A server defines its event subclasses on top of `VAuthenticatorEvent` (typed constructor
    arguments, plain-string state), binds the contracts, the dispatcher, the collector and the logger to it and declares
    them as beans (auth-server `EventsConfig`). A payload that must never be written, such as a password, implements `SensitivePayload`
  - `messaging`: sending messages between servers over a Channel (`domain`: `MessagePublisher`, `MessageSubscription`,
    `MessageHandler`, `ReceivedMessage`, `PermanentFailure`; `adapter`: `KafkaMessagePublisher`, `KafkaMessageSubscriptions`;
    `autoconfigure`: `MessagingAutoConfiguration`, `MessagingRequirementsAutoConfiguration`, `MessagingProperties`). Kafka is the only adapter, on top of Spring Boot's
    Kafka auto-configuration: `spring-kafka` is `optional`, and a server that sends or receives messages brings
    `spring-boot-starter-kafka`; without it the auto-configuration is off, and a server that declares a `MessageSubscription`
    anyway fails at startup (`MessagingRequirementsAutoConfiguration`) instead of silently receiving nothing. Connection, TLS and SASL stay under Boot's
    `spring.kafka.*`; the platform adds `messaging.publish-timeout` and `messaging.retry.*`. A Channel is a Kafka topic of the
    same name; its contract, the payload's shape (a string, usually JSON the server serializes itself), is kept by the
    server that publishes it, and its subscribers decide on their own what to do with each message (root
    `docs/adr/0003`): the platform knows no channel and no message type. `publish` waits for the broker to accept
    the message and throws `MessagePublishingException` otherwise, within `messaging.publish-timeout`: the platform sets the
    producer's `max.block.ms` to it, so an unreachable broker fails a publish in seconds, not the producer's default minute. A server receives a Channel by declaring a
    `MessageSubscription` bean, and then needs `spring.kafka.consumer.group-id`. A failed message is retried in place with
    exponential backoff, then set aside on the `<channel>-dead-letter` topic; a `PermanentFailure` goes there at once, so
    it never holds up the messages behind it. Payloads may carry secrets and are never logged: `ReceivedMessage` masks its
    payload, the producer listener logs no contents and `KafkaUtils`' producer-record formatter prints topic and partition only
  - `telemetry`: traces, metrics and logs over OTLP, on top of `spring-boot-starter-opentelemetry` (root `docs/adr/0004`), configured
    with Boot's own `management.*` keys and exported only once they name a collector. `TelemetryDefaults` (an
    `EnvironmentPostProcessor`, registered in `META-INF/spring.factories`) holds the defaults that differ from Boot's: every
    request traced, Kafka and SQL queries observed, no metrics export without `management.otlp.metrics.export.url`; the server's
    configuration wins. `SafeSpanExporter` wraps every `SpanExporter` bean and keeps secrets and personal data inside:
    only the attributes in `EXPORTED_ATTRIBUTES` are exported, and an error only as its type. `UntracedActuatorHandler`
    leaves actuator requests, and the work done for them, untraced; their metrics stay. An actuator on its own port has its own
    application context, where `UntracedActuatorFilter` does the same (registered in
    `ManagementContextConfiguration.imports`). `AwsTraceInterceptor` gives the calls of an AWS client a span naming the service and
    the operation only, and `outgoingCall` does it for any other call no library observes. `LogExport` adds the OpenTelemetry
    appender to the running Logback once a logs endpoint is configured, and takes it away on shutdown: log lines are exported as
    they are written, and the lines of the first moments of a startup are only in the server's own output
  - `i18n`: `I18nMessageRepository` reads the messages and errors of a scope (a key prefix) from the server's
    `i18n/messages_<lang>.properties` bundle, falling back to `i18n/messages.properties`; `I18nMessages`. The scopes,
    the bundles and how messages reach a page stay in the server (auth-server `I18nScope`, `I18nMessageInjector`)
  - `extensions`: server-agnostic Kotlin extensions: `toSha256`, `escapedForLog` (the log-forging guard every server
    must use for client-controlled text), `expirationTimeStampInSecondFromNow`, the Base64 `encoder`/`decoder`. Extensions
    on a server's types stay in that server (the auth server's `extentions` package)

## Conventions For Changes

- The platform holds mechanisms, never a server's concepts. A package that mixes the two is split when it moves: the server
  keeps its own types (events, client apps, accounts), the platform gets the generic part. The platform never imports a server.
- Every Document belongs to one server; the platform knows no Document Type of its own: the server names its types (a plain
  name, the first segment of the storage key `<type>/<path>`) and owns any cache on top of the repository.
- Each feature is wired by its own auto-configuration, listed in
  `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, and configured by its own
  properties. A missing or wrong setting stops the startup with a message naming the key
  (`DocumentStorageConfigurationException` for documents), never a generic missing-bean error. A server or test that
  defines its own bean turns the platform's off (`@ConditionalOnMissingBean`).
- Infrastructure clients come from the server: Document storage uses the server's `S3Client` bean. Integration SDKs are
  `optional` dependencies, loaded only by the code path that needs them, so a server that does not use them does not
  carry them.
- Every call a server makes to something else has a span: add the `AwsTraceInterceptor` bean to each AWS client you build
  (`overrideConfiguration { it.addExecutionInterceptor(awsTraceInterceptor) }`), build each `RestClient` from the injected builder,
  and wrap a call no library observes in `outgoingCall`.
- A library that writes new span attributes gets them exported only by adding their names to `EXPORTED_ATTRIBUTES`, after
  checking that none can hold a secret or say whose request it was (a path, a key, a parameter value, a message). Metrics
  are not filtered: call an HTTP service with a URI template and variables, never a built string, which would become the
  `uri` tag. Test what leaves with an `InMemorySpanExporter` bean, which goes through the same wrapping as the OTLP one.
- The Logback appender is not managed by Spring Boot: when Boot moves to a new OpenTelemetry version, move
  `opentelemetry-logback-appender.version` in the parent to the release built on it.
- A `KafkaAdmin` gets a fixed cluster id: without it, tracing asks the broker for the id before each send, for a minute
  when the broker is unreachable, past `messaging.publish-timeout`.
- Keep the `messaging.*` keys (`publish-timeout`, `retry.max-retries`, `retry.initial-interval`, `retry.multiplier`,
  `retry.max-interval`) and the `<channel>-dead-letter` topic name stable: the Helm chart renders the keys and creates the
  topics (a secured broker does not create them on first use), and a consuming server needs write access to its Channel's
  dead-letter topic. Renaming one is a breaking change with an upgrade note.
- Keep the `document.*` keys stable: `engine` (`s3` or `file-system`), `bucket-name`, `fs-base-path`. They are rendered
  by the Helm chart; renaming one is a breaking configuration change with an upgrade note.

## Build And Test

From the repo root (the Maven wrapper is there):

- `./mvnw install` builds the platform and every server
- `./mvnw test -pl platform/platform -am` for the platform only

`S3DocumentRepositoryTest` expects LocalStack on `localhost:4566` and `RedisCacheOperationTest` and `RedisSpansTest` Redis on `localhost:6379`, like the auth-server tests: CI provides it as a job
service; locally use `auth-server/src/test/resources/docker-compose.yml`. `DocumentAutoConfigurationTest`, `MessagingAutoConfigurationTest`,
the `telemetry` tests and `KafkaMessagingTest` (an embedded Kafka broker) need no infrastructure.
