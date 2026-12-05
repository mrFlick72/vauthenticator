package com.vauthenticator.platform.messaging.autoconfigure

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * How the platform sends and retries messages. Where the broker is and how to reach it securely (TLS, SASL) stay
 * under Spring Boot's `spring.kafka.*` keys.
 */
@ConfigurationProperties("messaging")
data class MessagingProperties(
    val publishTimeout: Duration = Duration.ofSeconds(10),
    val retry: Retry = Retry()
) {
    /** The retries of a failure that is not a Permanent Failure, before the message is set aside as a Dead Letter. */
    data class Retry(
        val maxRetries: Int = 5,
        val initialInterval: Duration = Duration.ofSeconds(1),
        val multiplier: Double = 2.0,
        val maxInterval: Duration = Duration.ofSeconds(10)
    )
}

class MessagingConfigurationException(message: String) : RuntimeException(message)
