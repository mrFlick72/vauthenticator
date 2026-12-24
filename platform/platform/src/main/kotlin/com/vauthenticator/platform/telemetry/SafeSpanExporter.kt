package com.vauthenticator.platform.telemetry

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.common.CompletableResultCode
import io.opentelemetry.sdk.trace.data.DelegatingSpanData
import io.opentelemetry.sdk.trace.data.EventData
import io.opentelemetry.sdk.trace.data.LinkData
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.data.StatusData
import io.opentelemetry.sdk.trace.export.SpanExporter

/**
 * Exports every span without secrets or personal data (root ADR 0004): a span says what kind of operation ran, never
 * whose it was. Attributes are kept only when listed in [EXPORTED_ATTRIBUTES], so what a new library writes on its
 * spans stays inside until someone has looked at it; an error is exported as its type, since its message, stack trace
 * and status text can name an account. It works on the span itself, so it covers every library, Micrometer or not.
 */
class SafeSpanExporter(private val delegate: SpanExporter) : SpanExporter {

    override fun export(spans: Collection<SpanData>): CompletableResultCode = delegate.export(spans.map(::SafeSpan))

    override fun flush(): CompletableResultCode = delegate.flush()

    override fun shutdown(): CompletableResultCode = delegate.shutdown()

    override fun toString() = "SafeSpanExporter($delegate)"
}

/**
 * The attributes that say what an operation is. Left out on purpose: `http.url` (the actual path, which can hold a
 * ticket or an email), `db.statement` and `lettuce.command.error` (a Redis key can hold a session id), `db.user`, and
 * the authorities and decision details of Spring Security.
 */
internal val EXPORTED_ATTRIBUTES = setOf(
    // HTTP, received and sent: uri is the route template
    "method", "uri", "status", "outcome", "exception", "client.name",
    // what is called, and where
    "peer.service", "net.peer.name", "net.peer.port", "network.peer.address", "network.peer.port", "net.transport",
    // AWS
    "aws.service", "aws.operation",
    // PostgreSQL: the statement with its placeholders; the values are in jdbc.params
    "jdbc.query[0]", "jdbc.datasource.name",
    // Redis
    "db.system", "db.operation", "db.redis.database_index",
    // Kafka
    "spring.kafka.template.name", "spring.kafka.listener.id",
    "messaging.system", "messaging.operation",
    "messaging.destination.name", "messaging.destination.kind", "messaging.source.name", "messaging.source.kind",
    "messaging.kafka.consumer.group", "messaging.kafka.client_id", "messaging.consumer.id",
    "messaging.kafka.source.partition", "messaging.kafka.message.offset",
    // Spring Security: the kind of authentication and its result
    "authentication.request.type", "authentication.method", "authentication.result.type", "authentication.failure.type",
    "spring.security.authentication.type", "spring.security.object", "spring.security.authorization.decision",
    "spring.security.reached.filter.section", "spring.security.reached.filter.name",
    "spring.security.filterchain.position", "spring.security.filterchain.size"
)

private val EXCEPTION_TYPE = AttributeKey.stringKey("exception.type")

private class SafeSpan(span: SpanData) : DelegatingSpanData(span) {

    private val safeAttributes = span.attributes.keepingOnly { it.key in EXPORTED_ATTRIBUTES }
    private val safeEvents = span.events.map { event ->
        EventData.create(event.epochNanos, event.name, event.attributes.keepingOnly { it == EXCEPTION_TYPE })
    }
    private val safeLinks = span.links.map { LinkData.create(it.spanContext) }
    private val safeStatus = StatusData.create(span.status.statusCode, "")

    override fun getAttributes(): Attributes = safeAttributes

    override fun getTotalAttributeCount(): Int = safeAttributes.size()

    override fun getEvents(): List<EventData> = safeEvents

    override fun getLinks(): List<LinkData> = safeLinks

    override fun getStatus(): StatusData = safeStatus
}

private fun Attributes.keepingOnly(allowed: (AttributeKey<*>) -> Boolean): Attributes =
    toBuilder().removeIf { !allowed(it) }.build()
