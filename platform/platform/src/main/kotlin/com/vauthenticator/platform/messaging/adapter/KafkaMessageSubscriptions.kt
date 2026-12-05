package com.vauthenticator.platform.messaging.adapter

import com.vauthenticator.platform.messaging.domain.MessageSubscription
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
import org.springframework.context.SmartLifecycle
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.listener.MessageListener
import org.springframework.kafka.listener.MessageListenerContainer

/** Starts and stops the Kafka listener container of every [MessageSubscription] with the application. */
class KafkaMessageSubscriptions(private val containers: List<MessageListenerContainer>) : SmartLifecycle {

    override fun start() = containers.forEach { it.start() }

    override fun stop() = containers.forEach { it.stop() }

    override fun isRunning() = containers.any { it.isRunning }
}

/**
 * Built from the server's listener container factory, so the container shares Boot's connection settings and the
 * platform's retry and Dead Letter handling.
 */
fun ConcurrentKafkaListenerContainerFactory<String, String>.createContainerFor(subscription: MessageSubscription) =
    createContainer(subscription.channel).apply {
        setupMessageListener(MessageListener<String, String> { record ->
            subscription.handler.handle(ReceivedMessage(record.topic(), record.key(), record.value()))
        })
        beanName = "messaging-${subscription.channel}"
    }
