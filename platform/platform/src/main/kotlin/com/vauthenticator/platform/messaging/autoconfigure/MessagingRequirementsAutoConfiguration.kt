package com.vauthenticator.platform.messaging.autoconfigure

import com.vauthenticator.platform.messaging.domain.MessageSubscription
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.util.ClassUtils

private val KAFKA_CLASSES = listOf(
    "org.springframework.kafka.core.KafkaTemplate",
    "org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer"
)

/**
 * [MessagingAutoConfiguration] is off without Kafka on the classpath. A server that declares a [MessageSubscription]
 * without it would then receive nothing and say nothing; this stops its startup instead, naming what to add.
 */
@AutoConfiguration
class MessagingRequirementsAutoConfiguration {

    @Bean
    fun messagingRequirements(
        subscriptions: ObjectProvider<MessageSubscription>,
        context: ApplicationContext
    ) = SmartInitializingSingleton {
        val kafkaPresent = KAFKA_CLASSES.all { ClassUtils.isPresent(it, context.classLoader) }
        if (!kafkaPresent && subscriptions.stream().findAny().isPresent) {
            throw MessagingConfigurationException(
                "the server receives messages but Kafka is not on the classpath: add spring-boot-starter-kafka"
            )
        }
    }
}
