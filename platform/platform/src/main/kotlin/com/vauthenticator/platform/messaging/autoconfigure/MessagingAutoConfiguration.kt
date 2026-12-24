package com.vauthenticator.platform.messaging.autoconfigure

import com.vauthenticator.platform.messaging.adapter.KafkaMessagePublisher
import com.vauthenticator.platform.messaging.adapter.KafkaMessageSubscriptions
import com.vauthenticator.platform.messaging.adapter.createContainerFor
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.common.TopicPartition
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.core.KafkaAdmin
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.KafkaUtils
import org.springframework.kafka.support.LoggingProducerListener
import org.springframework.kafka.support.ProducerListener
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries

private const val DEAD_LETTER_SUFFIX = "-dead-letter"
private const val GROUP_ID_KEY = "spring.kafka.consumer.group-id"
private const val CLUSTER_LABEL = "messaging"

/**
 * Messaging over Kafka, on top of Spring Boot's Kafka auto-configuration: only when Kafka is on the server's
 * classpath, so a server that sends no messages carries nothing. Payloads may carry secrets and are never logged.
 * It runs before Boot's, so that Boot's listener container factory and template pick up the platform's error handler
 * and producer listener.
 */
@AutoConfiguration(beforeName = ["org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"])
@ConditionalOnClass(KafkaTemplate::class, DefaultKafkaProducerFactoryCustomizer::class)
@EnableConfigurationProperties(MessagingProperties::class)
class MessagingAutoConfiguration {

    init {
        // KafkaTemplate's debug and trace logs print the whole record, payload included
        KafkaUtils.setProducerRecordFormatter { record -> "${record.topic()}-${record.partition()}" }
    }

    companion object {
        /**
         * Tracing labels each span with the cluster's id, which Spring Kafka asks the broker for before sending: with an
         * unreachable broker that wait is a minute, outside the publish timeout. A given id is never asked for.
         */
        @Bean
        @JvmStatic
        fun kafkaClusterIdNeverLookedUp() = object : BeanPostProcessor {
            override fun postProcessBeforeInitialization(bean: Any, beanName: String): Any {
                if (bean is KafkaAdmin && bean.clusterId == null) bean.setClusterId(CLUSTER_LABEL)
                return bean
            }
        }
    }

    @Bean
    @ConditionalOnMissingBean(ProducerListener::class)
    fun kafkaProducerListener(): ProducerListener<Any, Any> =
        LoggingProducerListener<Any, Any>().apply { setIncludeContents(false) }

    /** Without it, publishing to an unreachable broker blocks for the producer's default minute, not the publish timeout. */
    @Bean
    fun messagingProducerFactoryCustomizer(properties: MessagingProperties) =
        DefaultKafkaProducerFactoryCustomizer { factory ->
            factory.updateConfigs(mapOf(ProducerConfig.MAX_BLOCK_MS_CONFIG to properties.publishTimeout.toMillis()))
        }

    @Bean
    @ConditionalOnMissingBean(MessagePublisher::class)
    fun messagePublisher(
        kafkaTemplate: ObjectProvider<KafkaTemplate<String, String>>,
        properties: MessagingProperties
    ): MessagePublisher = KafkaMessagePublisher(kafkaTemplateFrom(kafkaTemplate), properties.publishTimeout)

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler::class)
    fun messagingErrorHandler(
        kafkaTemplate: ObjectProvider<KafkaTemplate<String, String>>,
        properties: MessagingProperties
    ): CommonErrorHandler {
        val deadLetter = DeadLetterPublishingRecoverer(kafkaTemplateFrom(kafkaTemplate)) { record, _ ->
            TopicPartition(record.topic() + DEAD_LETTER_SUFFIX, -1)
        }
        val backOff = ExponentialBackOffWithMaxRetries(properties.retry.maxRetries).apply {
            initialInterval = properties.retry.initialInterval.toMillis()
            multiplier = properties.retry.multiplier
            maxInterval = properties.retry.maxInterval.toMillis()
        }
        return DefaultErrorHandler(deadLetter, backOff).apply {
            addNotRetryableExceptions(PermanentFailure::class.java)
        }
    }

    @Bean
    fun kafkaMessageSubscriptions(
        containerFactory: ObjectProvider<ConcurrentKafkaListenerContainerFactory<String, String>>,
        subscriptions: ObjectProvider<MessageSubscription>
    ): KafkaMessageSubscriptions {
        val all = subscriptions.orderedStream().toList()
        if (all.isEmpty()) return KafkaMessageSubscriptions(emptyList())

        val factory = containerFactory.ifAvailable
            ?: throw MessagingConfigurationException(
                "the server receives messages but there is no Kafka listener container factory: add spring-boot-starter-kafka"
            )
        val groupId = factory.consumerFactory?.configurationProperties?.get(ConsumerConfig.GROUP_ID_CONFIG) as? String
        if (groupId.isNullOrBlank()) {
            throw MessagingConfigurationException(
                "$GROUP_ID_KEY is not set: it is required when the server receives messages"
            )
        }
        return KafkaMessageSubscriptions(all.map { factory.createContainerFor(it) })
    }

    private fun kafkaTemplateFrom(kafkaTemplate: ObjectProvider<KafkaTemplate<String, String>>) =
        kafkaTemplate.ifAvailable
            ?: throw MessagingConfigurationException(
                "there is no KafkaTemplate: a server sending messages adds spring-boot-starter-kafka"
            )
}
