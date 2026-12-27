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
  - `i18n`: `I18nMessageRepository` reads the messages and errors of a scope (a key prefix) from the server's
    `i18n/messages_<lang>.properties` bundle, falling back to `i18n/messages.properties`; `I18nMessages`. The scopes,
    the bundles and how messages reach a page stay in the server (auth-server `I18nScope`, `I18nMessageInjector`)
  - `extensions`: server-agnostic Kotlin extensions: `toSha256`, `escapedForLog` (the log-forging guard every server
    must use for client-controlled text), `expirationTimeStampInSecondFromNow`, the Base64 `encoder`/`decoder`. Extensions
    on a server's types stay in that server (the auth server's `extentions` package)
- `platform-otel-extension` (`vauthenticator-otel-extension`): an extension of the OpenTelemetry Java agent (root `docs/adr/0004`,
  `docs/telemetry.md`), loaded by the agent in the servers' images. `SafeSpanExporter` exports only the span attributes
  on its list, and `UntracedActuatorSampler` leaves the actuator out. No server depends on it
- `platform-browser-telemetry` (`vauthenticator-browser-telemetry`; npm, which Maven runs to package the script in a jar): the script the frontends load to report telemetry from the browser
  (root `docs/adr/0005`, its own `README.md`). `SafeSpanExporter` builds each span again from the values it knows, `PageViews` puts every span below
  the page on screen, `Names` turns an
  address into a declared name or `unknown`, and `OurServersPropagator` decides which calls carry a `traceparent`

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
- Keep the `messaging.*` keys (`publish-timeout`, `retry.max-retries`, `retry.initial-interval`, `retry.multiplier`,
  `retry.max-interval`) and the `<channel>-dead-letter` topic name stable: the Helm chart renders the keys and creates the
  topics (a secured broker does not create them on first use), and a consuming server needs write access to its Channel's
  dead-letter topic. Renaming one is a breaking change with an upgrade note.
- Keep the `document.*` keys stable: `engine` (`s3` or `file-system`), `bucket-name`, `fs-base-path`. They are rendered
  by the Helm chart; renaming one is a breaking configuration change with an upgrade note.
- Telemetry stays out of the servers and of `vauthenticator-platform`: use the agent's settings first, its extension when
  there is none. The extension is Java, with no dependency in its jar: the agent loads it where there is no Kotlin library.
- Add an attribute to `SafeSpanExporter`'s list only after checking that it cannot hold a secret or say whose request it was
  (a path, a key, a parameter value, a message). When `opentelemetry-javaagent.version` changes in the parent, move the
  extension's `opentelemetry.version` to the one inside the agent, and look at a trace: renamed attributes are dropped.
- The browser script follows the same rule: never send a URL, a message or an element's text, and never let its failure reach
  the page. Its OpenTelemetry packages are experimental and pinned to exact versions: after an upgrade look at the spans in a
  browser, since a renamed instrumentation or attribute is dropped without an error.

## Build And Test

From the repo root (the Maven wrapper is there):

- `./mvnw install` builds the platform and every server
- `./mvnw test -pl platform/platform -am` for the platform only
- in `platform/platform-browser-telemetry`: `npm ci`, `npm test`, `npm run typecheck`, `npm run build`

`S3DocumentRepositoryTest` expects LocalStack on `localhost:4566` and `RedisCacheOperationTest` Redis on `localhost:6379`, like the auth-server tests: CI provides it as a job
service; locally use `auth-server/src/test/resources/docker-compose.yml`. `DocumentAutoConfigurationTest`, `MessagingAutoConfigurationTest` and
`KafkaMessagingTest` (an embedded Kafka broker) need no infrastructure.
