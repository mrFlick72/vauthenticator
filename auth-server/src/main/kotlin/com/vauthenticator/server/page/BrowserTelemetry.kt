package com.vauthenticator.server.page

import com.vauthenticator.server.page.domain.Page
import org.springframework.boot.context.properties.ConfigurationProperties
import tools.jackson.databind.ObjectMapper

/** Telemetry from the browser (root `docs/adr/0005`): off until the collector's public address is set. */
@ConfigurationProperties("browser-telemetry")
data class BrowserTelemetryProperties(
    val collectorUrl: String = "",
    val samplingRate: Double = 1.0,
    /** The domain shared with management-ui, e.g. `example.com`: turns on the visit id. Empty: off. */
    val visitDomain: String = "",
    /** Sent to the collector, which can refuse other senders by it. Public: it is in the page. Empty: not sent. */
    val ingestKey: String = ""
) {
    init {
        if (samplingRate !in 0.0..1.0) {
            throw BrowserTelemetryConfigurationException("browser-telemetry.sampling-rate must be from 0 to 1, it is $samplingRate")
        }
        if (!ingestKey.matches(Regex("[A-Za-z0-9_-]*"))) {
            throw BrowserTelemetryConfigurationException("browser-telemetry.ingest-key can have only letters, digits, - and _")
        }
    }
}

class BrowserTelemetryConfigurationException(message: String) : RuntimeException(message)

/**
 * What the HTML templates tell the platform's telemetry script. They load it next to the page, not in it, so it also
 * reaches a page the tenant customized or kept from an older version.
 */
class BrowserTelemetry(
    private val properties: BrowserTelemetryProperties,
    val version: String,
    private val objectMapper: ObjectMapper
) {
    val enabled = properties.collectorUrl.isNotBlank()

    /** The script's settings, for the page the template is about to show: see `platform-browser-telemetry/README.md`. */
    fun settingsFor(assetBundle: String?): String =
        objectMapper.writeValueAsString(
            mapOf(
                "collector" to properties.collectorUrl,
                "service" to "vauthenticator-pages",
                "version" to version,
                "samplingRate" to properties.samplingRate,
                "page" to nameOf(assetBundle),
                "servers" to listOf("/"),
                "calls" to CALLS,
                "visitDomain" to properties.visitDomain,
                "ingestKey" to properties.ingestKey
            )
        )

    private fun nameOf(assetBundle: String?) =
        Page.entries.find { it.bundle == assetBundle }?.name?.lowercase()?.replace('_', ' ') ?: "unknown"

    companion object {
        /** Every call the Default Pages make: one that is not here is reported as `unknown`, so a test compares them. */
        val CALLS = listOf(
            "/api/accounts",
            "/api/mfa/challenge",
            "/api/mfa/enrollment",
            "/api/reset-password-challenge",
            "/api/reset-password/{ticket}"
        )
    }
}
