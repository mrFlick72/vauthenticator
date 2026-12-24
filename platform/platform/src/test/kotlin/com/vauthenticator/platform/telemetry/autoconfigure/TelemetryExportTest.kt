package com.vauthenticator.platform.telemetry.autoconfigure

import com.vauthenticator.platform.document.autoconfigure.DocumentAutoConfiguration
import io.micrometer.registry.otlp.OtlpMeterRegistry
import io.opentelemetry.sdk.logs.export.LogRecordExporter
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.micrometer.tracing.Tracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext

/** A whole application, so that the defaults are the ones a server really starts with. */
class TelemetryExportTest {

    @EnableAutoConfiguration(exclude = [DocumentAutoConfiguration::class])
    class AServer

    @Test
    fun `without a collector nothing is exported`() {
        aServer { context ->
            assertThat(context.beansOf(Tracer::class.java)).isNotEmpty // traces exist, for the ids in the logs
            assertThat(context.beansOf(SpanExporter::class.java)).isEmpty()
            assertThat(context.beansOf(LogRecordExporter::class.java)).isEmpty()
            assertThat(context.beansOf(OtlpMeterRegistry::class.java)).isEmpty()
        }
    }

    @Test
    fun `with a collector traces, metrics and logs are exported`() {
        aServer(
            "management.opentelemetry.tracing.export.otlp.endpoint=http://127.0.0.1:1/v1/traces",
            "management.opentelemetry.logging.export.otlp.endpoint=http://127.0.0.1:1/v1/logs",
            "management.otlp.metrics.export.url=http://127.0.0.1:1/v1/metrics"
        ) { context ->
            assertThat(context.beansOf(SpanExporter::class.java)).hasSize(1)
            assertThat(context.beansOf(LogRecordExporter::class.java)).hasSize(1)
            assertThat(context.beansOf(OtlpMeterRegistry::class.java)).hasSize(1)
        }
    }

    @Test
    fun `every request is traced unless the adopter lowers it`() {
        aServer { assertThat(it.samplingProbability()).isEqualTo("1.0") }
        aServer("management.tracing.sampling.probability=0.2") {
            assertThat(it.samplingProbability()).isEqualTo("0.2")
        }
    }

    private fun aServer(vararg properties: String, assertions: (ConfigurableApplicationContext) -> Unit) =
        SpringApplicationBuilder(AServer::class.java)
            .web(WebApplicationType.NONE)
            .run(*properties.map { "--$it" }.toTypedArray())
            .use(assertions)

    private fun <T : Any> ConfigurableApplicationContext.beansOf(type: Class<T>) = getBeansOfType(type).values

    private fun ConfigurableApplicationContext.samplingProbability() =
        environment.getProperty("management.tracing.sampling.probability")
}
