package com.vauthenticator.platform.otel

import io.opentelemetry.api.common.AttributeKey.longKey
import io.opentelemetry.api.common.AttributeKey.stringKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanBuilder
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.TextMapGetter
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk
import io.opentelemetry.sdk.trace.data.SpanData
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The extension is found and applied the way the agent does it, from its META-INF/services. */
class VAuthenticatorAgentExtensionTest {

    private val sdk = AutoConfiguredOpenTelemetrySdk.builder()
        .addPropertiesSupplier {
            mapOf("otel.traces.exporter" to "memory", "otel.metrics.exporter" to "none", "otel.logs.exporter" to "none")
        }
        .build().openTelemetrySdk
    private val tracer = sdk.getTracer("test")

    @AfterEach
    fun tearDown() = sdk.close()

    @Test
    fun `a request is exported with its route, never its path, query, address or browser`() {
        val span = exported(tracer.spanBuilder("GET /reset-password/{ticket}").setSpanKind(SpanKind.SERVER)) {
            it.setAttribute("http.request.method", "GET")
            it.setAttribute("http.route", "/reset-password/{ticket}")
            it.setAttribute(longKey("http.response.status_code"), 200L)
            it.setAttribute("url.path", "/reset-password/a-ticket")
            it.setAttribute("url.query", "email=user@email.com")
            it.setAttribute("url.full", "http://localhost/reset-password/a-ticket")
            it.setAttribute("client.address", "10.1.2.3")
            it.setAttribute("network.peer.address", "10.1.2.3")
            it.setAttribute("user_agent.original", "a browser")
        }

        assertEquals("GET /reset-password/{ticket}", span.name)
        assertEquals(
            mapOf(
                "http.request.method" to "GET",
                "http.route" to "/reset-password/{ticket}",
                "http.response.status_code" to 200L
            ),
            span.attributeMap()
        )
    }

    @Test
    fun `a query is exported with its placeholders`() {
        val span = exported(tracer.spanBuilder("SELECT ACCOUNT").setSpanKind(SpanKind.CLIENT)) {
            it.setAttribute("db.system", "postgresql")
            it.setAttribute("db.statement", "SELECT * FROM ACCOUNT WHERE username = ?")
            it.setAttribute("db.user", "postgres")
        }

        assertEquals(
            mapOf("db.system" to "postgresql", "db.statement" to "SELECT * FROM ACCOUNT WHERE username = ?"),
            span.attributeMap()
        )
    }

    @Test
    fun `a Redis command is exported without its key, which can hold a session id`() {
        val span = exported(tracer.spanBuilder("HGETALL").setSpanKind(SpanKind.CLIENT)) {
            it.setAttribute("db.system", "redis")
            it.setAttribute("db.statement", "HGETALL spring:session:sessions:a-session-id")
        }

        assertEquals(mapOf<String, Any>("db.system" to "redis"), span.attributeMap())
    }

    @Test
    fun `a statement of an unknown database is not exported`() {
        val span = exported(tracer.spanBuilder("query")) { it.setAttribute("db.statement", "FIND user@email.com") }

        assertEquals(emptyMap(), span.attributeMap())
    }

    @Test
    fun `a Kafka message is exported without its key`() {
        val span = exported(tracer.spanBuilder("events publish").setSpanKind(SpanKind.PRODUCER)) {
            it.setAttribute("messaging.destination.name", "events")
            it.setAttribute("messaging.kafka.message.key", "user@email.com")
        }

        assertEquals(mapOf<String, Any>("messaging.destination.name" to "events"), span.attributeMap())
    }

    @Test
    fun `an error is exported as its type only`() {
        val span = exported(tracer.spanBuilder("deliver")) {
            it.recordException(IllegalStateException("user@email.com was refused"))
            it.setStatus(StatusCode.ERROR, "user@email.com was refused")
        }

        assertEquals(StatusCode.ERROR, span.status.statusCode)
        assertEquals("", span.status.description)
        assertEquals(
            Attributes.of(stringKey("exception.type"), "java.lang.IllegalStateException"),
            span.events.single().attributes
        )
        assertFalse("user@email.com" in span.toString())
    }

    @Test
    fun `an attribute nobody has looked at is not exported`() {
        val span = exported(tracer.spanBuilder("new library")) { it.setAttribute("new.library.account", "user") }

        assertEquals(emptyMap(), span.attributeMap())
    }

    @Test
    fun `the actuator and what it calls are not traced`() {
        for (path in listOf("/actuator", "/actuator/health")) {
            val probe = server(path).startSpan()
            tracer.spanBuilder("SELECT").setParent(Context.root().with(probe)).startSpan().end()
            probe.end()
        }

        assertEquals(emptyList(), exportedSpans())
    }

    @Test
    fun `a request that only looks like the actuator is traced`() {
        server("/actuators").startSpan().end()

        assertEquals(1, exportedSpans().size)
    }

    @Test
    fun `the trace goes on to what a server calls, the caller's baggage does not`() {
        val traceparent = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"
        val propagator = sdk.propagators.textMapPropagator
        val received = propagator.extract(Context.root(), mapOf("traceparent" to traceparent, "baggage" to "a=caller"), Headers)
        val sent = mutableMapOf<String, String>()

        propagator.inject(received, sent) { to, key, value -> to!![key] = value }

        assertEquals(mapOf("traceparent" to traceparent), sent)
    }

    private object Headers : TextMapGetter<Map<String, String>> {
        override fun keys(carrier: Map<String, String>) = carrier.keys
        override fun get(carrier: Map<String, String>?, key: String) = carrier?.get(key)
    }

    private fun server(path: String): SpanBuilder =
        tracer.spanBuilder("GET").setSpanKind(SpanKind.SERVER).setAttribute("url.path", path)

    private fun exported(builder: SpanBuilder, operation: (Span) -> Unit): SpanData {
        builder.startSpan().also(operation).end()
        return exportedSpans().single()
    }

    private fun exportedSpans(): List<SpanData> {
        sdk.sdkTracerProvider.forceFlush().join(5, TimeUnit.SECONDS)
        return InMemoryExporterProvider.exporter.finishedSpanItems
    }

    private fun SpanData.attributeMap() = attributes.asMap().mapKeys { it.key.key }
}
