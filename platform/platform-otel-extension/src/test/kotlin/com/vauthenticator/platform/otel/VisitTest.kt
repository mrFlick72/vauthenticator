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
import kotlin.test.assertNull

private const val VISIT = "0123456789abcdef0123456789abcdef"

class VisitTest {

    private var sdk = sdk(enabled = true)

    @AfterEach
    fun tearDown() = sdk.close()

    @Test
    fun `a request belongs to the visit in its cookie, among others`() {
        assertEquals(VISIT, visitOf("cookie" to "SESSION=secret; vauthenticator_visit=$VISIT; other=1"))
    }

    @Test
    fun `anything but the exact shape is no visit`() {
        for (false_ in listOf("user@email.com", VISIT + "0", VISIT.uppercase(), "")) {
            assertNull(visitOf("cookie" to "vauthenticator_visit=$false_"))
        }
        assertNull(visitOf("cookie" to "not_vauthenticator_visit=$VISIT"))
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
    fun `off by default`() {
        sdk.close()
        sdk = sdk(enabled = false)

        assertNull(visitOf("cookie" to "vauthenticator_visit=$VISIT"))
    }

    private fun visitOf(vararg headers: Pair<String, String>): String? {
        InMemoryExporterProvider.exporter.reset()
        sdk.getTracer("test").spanBuilder("GET").setParent(received(*headers)).startSpan().end()
        return exported().single().attributes.get(stringKey("session.id"))
    }

    private fun exported(): List<SpanData> {
        sdk.sdkTracerProvider.forceFlush().join(5, TimeUnit.SECONDS)
        return InMemoryExporterProvider.exporter.finishedSpanItems
    }

    private fun received(vararg headers: Pair<String, String>): Context =
        sdk.propagators.textMapPropagator.extract(Context.root(), headers.toMap(), Headers)

    private fun sdk(enabled: Boolean) = AutoConfiguredOpenTelemetrySdk.builder()
        .addPropertiesSupplier {
            mapOf(
                "otel.traces.exporter" to "memory", "otel.metrics.exporter" to "none", "otel.logs.exporter" to "none",
                "vauthenticator.telemetry.visit.enabled" to "$enabled"
            )
        }
        .build().openTelemetrySdk

    private object Headers : TextMapGetter<Map<String, String>> {
        override fun keys(carrier: Map<String, String>) = carrier.keys
        override fun get(carrier: Map<String, String>?, key: String) = carrier?.get(key)
        override fun getAll(carrier: Map<String, String>?, key: String) = listOfNotNull(carrier?.get(key)).iterator()
    }
}
