package com.vauthenticator.platform.telemetry

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.Tracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention
import org.springframework.http.server.observation.ServerHttpObservationDocumentation
import org.springframework.http.server.observation.ServerRequestObservationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

private const val TICKET = "a-live-ticket"
private const val EMAIL = "mario@example.com"

class ExportedSpansTest {

    private val contextRunner = ApplicationContextRunner().withTelemetry()

    @Test
    fun `a request is exported with its route, never its actual path`() {
        contextRunner.run { context ->
            context.getBean(ObservationRegistry::class.java).request("/reset-password/$TICKET", "/reset-password/{ticket}")

            val span = context.exportedSpans().single()
            assertThat(span.name).isEqualTo("http get /reset-password/{ticket}")
            assertThat(span.attributes.asMap().mapKeys { it.key.key })
                .containsEntry("uri", "/reset-password/{ticket}")
                .containsEntry("status", "200")
            assertThat(span.toString()).doesNotContain(TICKET)
        }
    }

    @Test
    fun `an error is exported as its type, without its message`() {
        contextRunner.run { context ->
            val observation = Observation.start("an operation", context.getBean(ObservationRegistry::class.java))
            observation.error(IllegalStateException("no account for $EMAIL", RuntimeException("cause: $EMAIL")))
            observation.stop()

            val span = context.exportedSpans().single()
            assertThat(span.status.statusCode).isEqualTo(StatusCode.ERROR)
            assertThat(span.status.description).isEmpty()
            assertThat(span.events.single().name).isEqualTo("exception")
            assertThat(span.events.single().attributes.asMap())
                .isEqualTo(mapOf(AttributeKey.stringKey("exception.type") to "java.lang.IllegalStateException"))
            assertThat(span.toString()).doesNotContain(EMAIL)
        }
    }

    @Test
    fun `an attribute nobody has allowed is dropped, whatever library writes the span`() {
        contextRunner.run { context ->
            context.getBean(Tracer::class.java).spanBuilder("GET")
                .setAttribute("db.system", "redis")
                .setAttribute("db.statement", "GET session:$EMAIL")
                .addLink(
                    io.opentelemetry.api.trace.SpanContext.create(
                        "0af7651916cd43dd8448eb211c80319c", "b7ad6b7169203331",
                        io.opentelemetry.api.trace.TraceFlags.getSampled(),
                        io.opentelemetry.api.trace.TraceState.getDefault()
                    ),
                    Attributes.builder().put("whose", EMAIL).build()
                )
                .startSpan()
                .addEvent("found", Attributes.builder().put("account", EMAIL).build())
                .end()

            val span = context.exportedSpans().single()
            assertThat(span.attributes.asMap()).isEqualTo(mapOf(AttributeKey.stringKey("db.system") to "redis"))
            assertThat(span.events.single().name).isEqualTo("found")
            assertThat(span.links).hasSize(1)
            assertThat(span.totalAttributeCount).isEqualTo(1)
            assertThat(span.toString()).doesNotContain(EMAIL)
        }
    }

    @Test
    fun `an actuator request leaves no spans, nor does the work done for it`() {
        contextRunner.run { context ->
            val registry = context.getBean(ObservationRegistry::class.java)
            registry.request("/actuator/health", "/actuator/health") {
                Observation.createNotStarted("a database check", registry).observe {}
            }
            registry.request("/api/keys", "/api/keys")

            assertThat(context.exportedSpans().map { it.name }).containsExactly("http get /api/keys")
        }
    }

    @Test
    fun `the actuator is found under the server's own base path`() {
        contextRunner.withPropertyValues("management.endpoints.web.base-path=/management").run { context ->
            val registry = context.getBean(ObservationRegistry::class.java)
            registry.request("/management/health", "/management/health")
            registry.request("/management-reports", "/management-reports")

            assertThat(context.exportedSpans().map { it.name }).containsExactly("http get /management-reports")
        }
    }

    @Test
    fun `a request continues its caller's trace`() {
        contextRunner.run { context ->
            context.getBean(ObservationRegistry::class.java).request(
                "/api/keys", "/api/keys", "traceparent" to "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01"
            )

            assertThat(context.exportedSpans().single().traceId).isEqualTo("0af7651916cd43dd8448eb211c80319c")
        }
    }

    private fun ObservationRegistry.request(
        path: String, route: String, vararg headers: Pair<String, String>, work: () -> Unit = {}
    ) {
        val request = MockHttpServletRequest("GET", path).apply { headers.forEach { addHeader(it.first, it.second) } }
        val exchange = ServerRequestObservationContext(request, MockHttpServletResponse())
        exchange.pathPattern = route
        ServerHttpObservationDocumentation.HTTP_SERVLET_SERVER_REQUESTS
            .observation(null, DefaultServerRequestObservationConvention(), { exchange }, this)
            .observe(work)
    }
}
