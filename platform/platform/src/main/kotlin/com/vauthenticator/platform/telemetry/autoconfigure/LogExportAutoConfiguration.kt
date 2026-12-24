package com.vauthenticator.platform.telemetry.autoconfigure

import ch.qos.logback.classic.LoggerContext
import com.vauthenticator.platform.telemetry.LogExport
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.sdk.logs.export.LogRecordExporter
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration
import org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.OtlpLoggingAutoConfiguration
import org.springframework.context.annotation.Bean

/** Only when there is somewhere to send the logs: Boot has an exporter once the logs endpoint is configured. */
@AutoConfiguration(after = [OpenTelemetrySdkAutoConfiguration::class, OtlpLoggingAutoConfiguration::class])
@ConditionalOnBean(OpenTelemetry::class, LogRecordExporter::class)
class LogExportAutoConfiguration {

    @Bean
    fun logExport(openTelemetry: OpenTelemetry) =
        LogExport(LoggerFactory.getILoggerFactory() as LoggerContext, openTelemetry)
}
