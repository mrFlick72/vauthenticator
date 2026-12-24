package com.vauthenticator.platform.telemetry.autoconfigure

import com.vauthenticator.platform.telemetry.SafeSpanExporter
import io.opentelemetry.sdk.trace.export.SpanExporter
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.SpanExporters
import org.springframework.context.annotation.Bean

@AutoConfiguration(before = [OpenTelemetryTracingAutoConfiguration::class])
class TelemetryAutoConfiguration {

    /** In place of Boot's own. Not replaceable on purpose: a server defining a second one does not start. */
    @Bean
    fun safeSpanExporters(exporters: ObjectProvider<SpanExporter>): SpanExporters =
        SpanExporters.of(exporters.orderedStream().map { SafeSpanExporter(it) }.toList())
}
