package com.vauthenticator.platform.telemetry.autoconfigure

import ch.qos.logback.classic.Logger
import com.vauthenticator.platform.document.autoconfigure.DocumentAutoConfiguration
import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.micrometer.tracing.Tracer
import io.opentelemetry.sdk.logs.SdkLoggerProvider
import io.opentelemetry.sdk.logs.data.LogRecordData
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import java.util.concurrent.TimeUnit

class LogExportTest {

    private val logger = LoggerFactory.getLogger(LogExportTest::class.java)

    @EnableAutoConfiguration(exclude = [DocumentAutoConfiguration::class])
    class AServer

    @EnableAutoConfiguration(exclude = [DocumentAutoConfiguration::class])
    class AServerWithACollector {
        @Bean
        fun logsInMemory(): InMemoryLogRecordExporter = InMemoryLogRecordExporter.create()
    }

    @Test
    fun `a log line is exported as written, with the trace it belongs to`() {
        run(AServerWithACollector::class.java).use { context ->
            var traceId: String? = null
            Observation.createNotStarted("a request", context.getBean(ObservationRegistry::class.java)).observe {
                traceId = context.getBean(Tracer::class.java).currentSpan()?.context()?.traceId()
                logger.warn("Account found for {} username", "mario")
            }

            val line = context.exportedLogs().single { it.instrumentationScopeInfo.name == LogExportTest::class.java.name }
            assertThat(line.bodyValue?.asString()).isEqualTo("Account found for mario username")
            assertThat(line.severityText).isEqualTo("WARN")
            assertThat(traceId).isNotNull()
            assertThat(line.spanContext.traceId).isEqualTo(traceId)
        }
    }

    @Test
    fun `an exported error carries its exception`() {
        run(AServerWithACollector::class.java).use { context ->
            logger.error("the job failed", IllegalStateException("the provider is down"))

            val line = context.exportedLogs().single { it.instrumentationScopeInfo.name == LogExportTest::class.java.name }
            assertThat(line.attributes.asMap().mapKeys { it.key.key })
                .containsEntry("exception.type", "java.lang.IllegalStateException")
                .containsEntry("exception.message", "the provider is down")
        }
    }

    @Test
    fun `without a collector the logging is left as it is`() {
        val before = rootAppenders()
        run(AServer::class.java).use { assertThat(rootAppenders()).hasSameSizeAs(before) }
    }

    @Test
    fun `a stopped server leaves nothing behind in the logging`() {
        run(AServer::class.java).close()
        val before = rootAppenders()

        val context = run(AServerWithACollector::class.java)
        assertThat(rootAppenders()).hasSize(before.size + 1)
        context.close()

        assertThat(rootAppenders()).hasSameSizeAs(before)
    }

    private fun run(server: Class<*>): ConfigurableApplicationContext =
        SpringApplicationBuilder(server).web(WebApplicationType.NONE).run()

    private fun ConfigurableApplicationContext.exportedLogs(): List<LogRecordData> {
        getBean(SdkLoggerProvider::class.java).forceFlush().join(10, TimeUnit.SECONDS)
        return getBean(InMemoryLogRecordExporter::class.java).finishedLogRecordItems
    }

    private fun rootAppenders() =
        (LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger).iteratorForAppenders().asSequence().toList()
}
