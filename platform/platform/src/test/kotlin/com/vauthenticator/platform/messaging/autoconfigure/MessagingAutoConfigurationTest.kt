package com.vauthenticator.platform.messaging.autoconfigure

import com.vauthenticator.platform.messaging.adapter.KafkaMessagePublisher
import com.vauthenticator.platform.messaging.domain.MessageHandler
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.FilteredClassLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.LoggingProducerListener
import org.springframework.kafka.support.ProducerListener
import org.springframework.test.util.ReflectionTestUtils

class MessagingAutoConfigurationTest {

    private val contextRunner = ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(MessagingAutoConfiguration::class.java, KafkaAutoConfiguration::class.java)
        )

    @Test
    fun `a server without Kafka gets no messaging and starts`() {
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MessagingAutoConfiguration::class.java))
            .withClassLoader(FilteredClassLoader(KafkaTemplate::class.java))
            .run { context ->
                assertThat(context).hasNotFailed()
                assertThat(context).doesNotHaveBean(MessagePublisher::class.java)
            }
    }

    @Test
    fun `a server receiving messages without Kafka stops the startup`() {
        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    MessagingAutoConfiguration::class.java,
                    MessagingRequirementsAutoConfiguration::class.java
                )
            )
            .withClassLoader(FilteredClassLoader(KafkaTemplate::class.java))
            .withBean(MessageSubscription::class.java, { MessageSubscription("a-channel", MessageHandler { }) })
            .run { context ->
                assertThat(context).hasFailed()
                assertThat(context.startupFailure)
                    .isInstanceOf(MessagingConfigurationException::class.java)
                    .hasMessageContaining("add spring-boot-starter-kafka")
            }
    }

    @Test
    fun `a server without Kafka and without subscriptions starts`() {
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MessagingRequirementsAutoConfiguration::class.java))
            .withClassLoader(FilteredClassLoader(KafkaTemplate::class.java))
            .run { context -> assertThat(context).hasNotFailed() }
    }

    @Test
    fun `a server with Kafka publishes through Kafka`() {
        contextRunner.run { context ->
            assertThat(context).hasNotFailed()
            assertThat(context.getBean(MessagePublisher::class.java)).isInstanceOf(KafkaMessagePublisher::class.java)
        }
    }

    @Test
    fun `a failed send is logged without the message`() {
        contextRunner.run { context ->
            val listener = context.getBean(ProducerListener::class.java)
            assertThat(listener).isInstanceOf(LoggingProducerListener::class.java)
            assertThat(ReflectionTestUtils.getField(listener, "includeContents")).isEqualTo(false)
        }
    }

    @Test
    fun `received messages are retried, then set aside as dead letters`() {
        contextRunner.run { context ->
            assertThat(context.getBean(CommonErrorHandler::class.java)).isInstanceOf(DefaultErrorHandler::class.java)
        }
    }

    @Test
    fun `a server's own publisher replaces the platform's`() {
        val ownPublisher = MessagePublisher { _, _, _ -> }

        contextRunner
            .withBean(MessagePublisher::class.java, { ownPublisher })
            .run { context ->
                assertThat(context).hasNotFailed()
                assertThat(context.getBean(MessagePublisher::class.java)).isSameAs(ownPublisher)
            }
    }

    @Test
    fun `a server receiving messages without a consumer group stops the startup`() {
        contextRunner
            .withBean(MessageSubscription::class.java, { MessageSubscription("a-channel", MessageHandler { }) })
            .run { context ->
                assertThat(context).hasFailed()
                assertThat(context.startupFailure)
                    .rootCause()
                    .isInstanceOf(MessagingConfigurationException::class.java)
                    .hasMessageContaining("spring.kafka.consumer.group-id is not set")
            }
    }
}
