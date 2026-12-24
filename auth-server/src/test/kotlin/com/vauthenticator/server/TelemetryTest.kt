package com.vauthenticator.server

import com.vauthenticator.server.support.JdbcUtils
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.web.server.LocalManagementPort
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.test.annotation.DirtiesContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.TimeUnit

private const val TICKET = "a-live-ticket"
private const val CLIENT_ID = "an-unknown-client"

/** The whole server, configured as in the local environment: what a collector would receive for its requests. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.config.additional-location=file:local/application.yml",
        "management.server.port=0",
        "vauthenticator.cache.client-application.enabled=true",
        "spring.kafka.bootstrap-servers=127.0.0.1:1",
        // no collector: the local environment's is not there when the tests run
        "management.tracing.export.otlp.enabled=false",
        "management.logging.export.otlp.enabled=false",
        "management.otlp.metrics.export.url="
    ]
)
@DirtiesContext // its scheduled jobs must not run next to other tests
class TelemetryTest {

    @TestConfiguration
    class ACollector {
        @Bean
        fun spansInMemory(): InMemorySpanExporter = InMemorySpanExporter.create()
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUp() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
        }
    }

    @LocalServerPort
    var port: Int = 0

    @LocalManagementPort
    var managementPort: Int = 0

    @Autowired
    lateinit var exporter: InMemorySpanExporter

    @Autowired
    lateinit var tracerProvider: SdkTracerProvider

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun forgetSpans() {
        exportedSpans()
        exporter.reset()
    }

    @Test
    fun `opening a reset link leaves its ticket in no span`() {
        assertThat(get(port, "/reset-password/$TICKET")).isEqualTo(200)

        val spans = exportedSpans()
        assertThat(spans.map { it.name }).contains("http get /reset-password/{ticket}")
        assertThat(spans.toString()).doesNotContain(TICKET)
    }

    @Test
    fun `redeeming a ticket shows its query, without the ticket`() {
        val reset = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/reset-password/$TICKET"))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString("""{"newPassword":"a-password"}""")).build()
        http.send(reset, HttpResponse.BodyHandlers.ofString())

        val spans = exportedSpans()
        val request = spans.single { it.name == "http put /api/reset-password/{ticket}" }
        val queries = spans.filter { it.tag("jdbc.query[0]") != null }
        assertThat(queries).isNotEmpty().allSatisfy {
            assertThat(it.kind).isEqualTo(SpanKind.CLIENT)
            assertThat(it.traceId).isEqualTo(request.traceId)
        }
        assertThat(spans.map { it.name }).contains("query").doesNotContain("connection", "result-set")
        assertThat(spans.toString()).doesNotContain(TICKET, "a-password")
    }

    @Test
    fun `reading a cached client application shows as Redis commands, without naming it`() {
        get(port, "/oauth2/authorize?response_type=code&scope=openid&client_id=$CLIENT_ID&redirect_uri=http://localhost")

        val spans = exportedSpans()
        val request = spans.single { it.kind == SpanKind.SERVER }
        assertThat(spans.filter { it.tag("db.system") == "redis" && it.traceId == request.traceId }).isNotEmpty()
        assertThat(spans.toString()).doesNotContain(CLIENT_ID)
    }

    @Test
    fun `a health check, database and Redis included, leaves no spans`() {
        assertThat(get(managementPort, "/actuator/health")).isEqualTo(200)

        // a new Redis connection introduces itself outside any request
        assertThat(exportedSpans().filter { it.name !in setOf("hello", "client") }).isEmpty()
    }

    private fun get(port: Int, path: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$port$path")).GET().build(), HttpResponse.BodyHandlers.ofString()
    ).statusCode()

    private fun exportedSpans(): List<SpanData> {
        tracerProvider.forceFlush().join(10, TimeUnit.SECONDS)
        return exporter.finishedSpanItems
    }

    private fun SpanData.tag(name: String) = attributes.asMap().entries.find { it.key.key == name }?.value?.toString()
}
