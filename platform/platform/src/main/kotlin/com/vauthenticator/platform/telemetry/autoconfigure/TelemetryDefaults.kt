package com.vauthenticator.platform.telemetry.autoconfigure

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

private const val METRICS_URL = "management.otlp.metrics.export.url"

/**
 * The defaults of every server where they differ from Spring Boot's; the server's own configuration always wins.
 * Traces and logs are exported once they have an endpoint, but Boot sends metrics to the local machine without one.
 */
class TelemetryDefaults : EnvironmentPostProcessor, Ordered {

    /** Last, once the server's configuration files are read. */
    override fun getOrder() = Ordered.LOWEST_PRECEDENCE

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        val defaults = mutableMapOf<String, Any>(
            "management.tracing.sampling.probability" to "1.0",
            "spring.kafka.template.observation-enabled" to "true",
            "spring.kafka.listener.observation-enabled" to "true",
            // a span for each query, not for each connection taken from the pool and each result read
            "jdbc.includes" to "query",
            // Boot's Redis health check is reactive: without it, its command would not belong to the actuator's request
            "spring.reactor.context-propagation" to "auto"
        )
        if (environment.getProperty(METRICS_URL).isNullOrBlank()) {
            defaults["management.otlp.metrics.export.enabled"] = "false"
        }
        environment.propertySources.addLast(MapPropertySource("vauthenticatorTelemetryDefaults", defaults))
    }
}
