package com.vauthenticator.platform.messaging.adapter

import com.vauthenticator.platform.messaging.autoconfigure.MessagingAutoConfiguration
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.platform.messaging.domain.MessagePublishingException
import org.springframework.kafka.KafkaException
import org.springframework.kafka.core.KafkaTemplate
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Publishes to the Kafka topic named as the Channel and waits, up to [timeout], for the broker to accept it. The
 * producer's own wait before sending (`max.block.ms`) is bounded by the same timeout in [MessagingAutoConfiguration].
 */
class KafkaMessagePublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val timeout: Duration
) : MessagePublisher {

    override fun publish(channel: String, key: String, payload: String) {
        try {
            kafkaTemplate.send(channel, key, payload).get(timeout.toMillis(), TimeUnit.MILLISECONDS)
        } catch (e: KafkaException) {
            throw MessagePublishingException("the message could not be published to channel $channel", e.cause ?: e)
        } catch (e: ExecutionException) {
            throw MessagePublishingException("the message could not be published to channel $channel", e.cause)
        } catch (e: TimeoutException) {
            throw MessagePublishingException("the message was not accepted by channel $channel within $timeout", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw MessagePublishingException("publishing to channel $channel was interrupted", e)
        }
    }
}
