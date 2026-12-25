package com.vauthenticator.platform.otel

import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties
import io.opentelemetry.sdk.autoconfigure.spi.traces.ConfigurableSpanExporterProvider
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter

/** The collector of the tests, chosen with `otel.traces.exporter=memory`. */
class InMemoryExporterProvider : ConfigurableSpanExporterProvider {
    override fun getName() = "memory"
    override fun createExporter(config: ConfigProperties) = InMemorySpanExporter.create().also { exporter = it }

    companion object {
        /** the one of the last SDK built: closing an SDK stops its exporter */
        lateinit var exporter: InMemorySpanExporter
            private set
    }
}
