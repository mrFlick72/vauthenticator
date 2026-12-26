package com.vauthenticator.platform.otel

import io.opentelemetry.api.common.AttributeKey.stringKey
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.TextMapGetter
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk
import io.opentelemetry.sdk.trace.data.SpanData
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

private const val VISIT = "0123456789abcdef0123456789abcdef"

class VisitTest {

    private val sdk = AutoConfiguredOpenTelemetrySdk.builder()
        .addPropertiesSupplier {
            mapOf("otel.traces.exporter" to "memory", "otel.metrics.exporter" to "none", "otel.logs.exporter" to "none")
        }
        .build().openTelemetrySdk

    @AfterEach
    fun tearDown() = sdk.close()

    @Test
    fun `a request belongs to the visit in its cookie, among others`() {
        assertEquals(listOf<String?>(VISIT), visitsOf("SESSION=secret; vauthenticator_visit=$VISIT; other=1"))
    }

    @Test
    fun `anything but the exact shape is no visit`() {
        val visits = visitsOf(
            "vauthenticator_visit=user@email.com", "vauthenticator_visit=${VISIT}0", "vauthenticator_visit=${VISIT.uppercase()}",
            "vauthenticator_visit=", "not_vauthenticator_visit=$VISIT"
        )

        assertEquals(List<String?>(5) { null }, visits)
    }

    @Test
    fun `what the request does inside the server belongs to its visit`() {
        val request = received("cookie" to "vauthenticator_visit=$VISIT")
        val span = sdk.getTracer("test").spanBuilder("GET").setParent(request).startSpan()
        sdk.getTracer("test").spanBuilder("SELECT").setParent(request.with(span)).startSpan().end()
        span.end()

        assertEquals(listOf<String?>(VISIT, VISIT), exported().map { it.attributes.get(stringKey("session.id")) })
    }

    @Test
    fun `the visit is not sent to what the server calls`() {
        val request = received("cookie" to "vauthenticator_visit=$VISIT")
        val call = sdk.getTracer("test").spanBuilder("POST").setParent(request).startSpan()
        val sent = mutableMapOf<String, String>()
        sdk.propagators.textMapPropagator.inject(request.with(call), sent) { to, key, value -> to!![key] = value }

        assertEquals(setOf("traceparent"), sent.keys)
    }

    @Test
    fun `a request without the cookie has no visit`() {
        assertEquals(listOf<String?>(null, null), visitsOf(null, "SESSION=secret"))
    }

    /** The visit of one request for each `Cookie` header, `null` being a request without one. */
    private fun visitsOf(vararg cookies: String?): List<String?> {
        for (cookie in cookies) {
            val headers = listOfNotNull(cookie?.let { "cookie" to it }).toTypedArray()
            sdk.getTracer("test").spanBuilder("GET").setParent(received(*headers)).startSpan().end()
        }
        return exported().map { it.attributes.get(stringKey("session.id")) }
    }

    /** Once in a test: a flush asked for while the one before it is ending returns without exporting. */
    private fun exported(): List<SpanData> {
        sdk.sdkTracerProvider.forceFlush().join(5, TimeUnit.SECONDS)
        return InMemoryExporterProvider.exporter.finishedSpanItems
    }

    private fun received(vararg headers: Pair<String, String>): Context =
        sdk.propagators.textMapPropagator.extract(Context.root(), headers.toMap(), Headers)

    private object Headers : TextMapGetter<Map<String, String>> {
        override fun keys(carrier: Map<String, String>) = carrier.keys
        override fun get(carrier: Map<String, String>?, key: String) = carrier?.get(key)
        override fun getAll(carrier: Map<String, String>?, key: String) = listOfNotNull(carrier?.get(key)).iterator()
    }
}
