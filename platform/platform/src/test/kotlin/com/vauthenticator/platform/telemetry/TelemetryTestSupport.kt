package com.vauthenticator.platform.telemetry

import com.vauthenticator.platform.telemetry.autoconfigure.TelemetryAutoConfiguration
import com.vauthenticator.platform.telemetry.autoconfigure.TelemetryDefaults
import com.vauthenticator.platform.telemetry.autoconfigure.UntracedActuatorAutoConfiguration
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import org.springframework.boot.SpringApplication
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration
import org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration
import org.springframework.boot.test.context.assertj.AssertableApplicationContext
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import java.util.concurrent.TimeUnit

/**
 * The tracing of a real server, with the platform's defaults, exporting to memory. The exporter is a bean, as the OTLP
 * one is, so what it holds is what a collector would receive.
 */
fun ApplicationContextRunner.withTelemetry(): ApplicationContextRunner =
    withInitializer { TelemetryDefaults().postProcessEnvironment(it.environment, SpringApplication()) }
        .withConfiguration(
            AutoConfigurations.of(
                TelemetryAutoConfiguration::class.java,
                UntracedActuatorAutoConfiguration::class.java,
                ObservationAutoConfiguration::class.java,
                OpenTelemetrySdkAutoConfiguration::class.java,
                OpenTelemetryTracingAutoConfiguration::class.java,
                MicrometerTracingAutoConfiguration::class.java
            )
        )
        .withBean(InMemorySpanExporter::class.java, { InMemorySpanExporter.create() })

fun AssertableApplicationContext.exportedSpans(): List<SpanData> {
    getBean(SdkTracerProvider::class.java).forceFlush().join(10, TimeUnit.SECONDS)
    return getBean(InMemorySpanExporter::class.java).finishedSpanItems
}
