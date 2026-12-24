package com.vauthenticator.platform.messaging.adapter

import com.vauthenticator.platform.messaging.autoconfigure.MessagingAutoConfiguration
import com.vauthenticator.platform.messaging.domain.MessageHandler
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.platform.messaging.domain.MessagePublishingException
import com.vauthenticator.platform.messaging.domain.MessageSubscription
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
import com.vauthenticator.platform.telemetry.exportedSpans
import com.vauthenticator.platform.telemetry.withTelemetry
import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.opentelemetry.api.trace.SpanKind
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker
import java.time.Duration
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private const val SECRET = "123456-the-mfa-code"

@ExtendWith(OutputCaptureExtension::class)
class KafkaMessagingTest {

    companion object {
        private val broker = EmbeddedKafkaKraftBroker(1, 1)

        @BeforeAll
        @JvmStatic
        fun startBroker() = broker.afterPropertiesSet()

        @AfterAll
        @JvmStatic
        fun stopBroker() = broker.destroy()
    }

    private fun contextRunner() = ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(MessagingAutoConfiguration::class.java, KafkaAutoConfiguration::class.java)
        )
        .withPropertyValues(
            "spring.kafka.bootstrap-servers=${broker.brokersAsString}",
            "spring.kafka.consumer.group-id=a-server",
            "spring.kafka.consumer.auto-offset-reset=earliest",
            "messaging.retry.max-retries=2",
            "messaging.retry.initial-interval=10ms",
            "messaging.retry.max-interval=20ms"
        )

    @Test
    fun `a published message reaches the channel's handler`() {
        val channel = newChannel()
        val received = CopyOnWriteArrayList<ReceivedMessage>()

        contextRunner()
            .withBean(MessageSubscription::class.java, { MessageSubscription(channel, MessageHandler { received.add(it) }) })
            .run { context ->
                context.getBean(MessagePublisher::class.java).publish(channel, "a-key", "a payload")

                eventually { assertThat(received).containsExactly(ReceivedMessage(channel, "a-key", "a payload")) }
            }
    }

    @Test
    fun `a message that fails for a while is retried until it is handled`() {
        val channel = newChannel()
        val attempts = AtomicInteger()
        val handled = CopyOnWriteArrayList<String>()
        val flakyHandler = MessageHandler {
            if (attempts.incrementAndGet() < 2) throw IllegalStateException("the provider is down")
            handled.add(it.payload)
        }

        contextRunner()
            .withBean(MessageSubscription::class.java, { MessageSubscription(channel, flakyHandler) })
            .run { context ->
                context.getBean(MessagePublisher::class.java).publish(channel, "a-key", "a payload")

                eventually { assertThat(handled).containsExactly("a payload") }
                assertThat(deadLettersOf(channel)).isEmpty()
            }
    }

    @Test
    fun `a permanent failure is set aside at once, without retries`(output: CapturedOutput) {
        val channel = newChannel()
        val attempts = AtomicInteger()
        val handler = MessageHandler {
            attempts.incrementAndGet()
            throw PermanentFailure("the template is not set up")
        }

        contextRunner()
            .withBean(MessageSubscription::class.java, { MessageSubscription(channel, handler) })
            .run { context ->
                context.getBean(MessagePublisher::class.java).publish(channel, "a-key", SECRET)

                eventually { assertThat(deadLettersOf(channel)).containsExactly(SECRET) }
                assertThat(attempts.get()).isEqualTo(1)
            }
        assertThat(output).contains(channel) // the capture sees this run's logs
        assertThat(output).doesNotContain(SECRET)
    }

    @Test
    fun `a message still failing after its retries is set aside`(output: CapturedOutput) {
        val channel = newChannel()
        val attempts = AtomicInteger()
        val handler = MessageHandler {
            attempts.incrementAndGet()
            throw IllegalStateException("the provider is down")
        }

        contextRunner()
            .withBean(MessageSubscription::class.java, { MessageSubscription(channel, handler) })
            .run { context ->
                context.getBean(MessagePublisher::class.java).publish(channel, "a-key", SECRET)

                eventually { assertThat(deadLettersOf(channel)).containsExactly(SECRET) }
                assertThat(attempts.get()).isEqualTo(3)
            }
        assertThat(output).contains(channel) // the capture sees this run's logs
        assertThat(output).doesNotContain(SECRET)
    }

    @Test
    fun `publishing to an unreachable broker fails within the publish timeout`() {
        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(MessagingAutoConfiguration::class.java, KafkaAutoConfiguration::class.java)
            )
            .withPropertyValues("spring.kafka.bootstrap-servers=127.0.0.1:1", "messaging.publish-timeout=1s")
            .run { context ->
                val publisher = context.getBean(MessagePublisher::class.java)
                val start = System.nanoTime()

                assertThatThrownBy { publisher.publish(newChannel(), "a-key", SECRET) }
                    .isInstanceOf(MessagePublishingException::class.java)
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5))
            }
    }

    @Test
    fun `publishing to an unreachable broker fails within the publish timeout when it is traced too`() {
        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(MessagingAutoConfiguration::class.java, KafkaAutoConfiguration::class.java)
            )
            .withTelemetry()
            .withPropertyValues("spring.kafka.bootstrap-servers=127.0.0.1:1", "messaging.publish-timeout=1s")
            .run { context ->
                val start = System.nanoTime()

                assertThatThrownBy {
                    context.getBean(MessagePublisher::class.java).publish(newChannel(), "a-key", SECRET)
                }.isInstanceOf(MessagePublishingException::class.java)
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5))
                assertThat(context.exportedSpans().filter { it.kind == SpanKind.PRODUCER }).hasSize(1)
            }
    }

    @Test
    fun `a message carries its trace in the traceparent header`() {
        val channel = newChannel()

        contextRunner().withTelemetry().run { context ->
            context.getBean(MessagePublisher::class.java).publish(channel, "a-key", "a payload")

            eventually {
                val sent = context.exportedSpans().filter { it.kind == SpanKind.PRODUCER }
                val traceparents = recordsOf(channel).map { String(it.headers().lastHeader("traceparent").value()) }
                assertThat(traceparents).hasSize(1).isEqualTo(sent.map { "00-${it.traceId}-${it.spanId}-${it.spanContext.traceFlags.asHex()}" })
            }
        }
    }

    @Test
    fun `a message, its retries and its dead letter belong to the trace that published it`() {
        val channel = newChannel()
        val handler = MessageHandler { throw IllegalStateException("the provider is down") }

        contextRunner()
            .withTelemetry()
            .withBean(MessageSubscription::class.java, { MessageSubscription(channel, handler) })
            .run { context ->
                Observation.createNotStarted("a request", context.getBean(ObservationRegistry::class.java)).observe {
                    context.getBean(MessagePublisher::class.java).publish(channel, "a-key", SECRET)
                }

                eventually { assertThat(deadLettersOf(channel)).containsExactly(SECRET) }
                eventually {
                    val spans = context.exportedSpans()
                    assertThat(spans.map { it.name }).containsExactlyInAnyOrder(
                        "a request", "$channel send",
                        "$channel process", "$channel process", "$channel process",
                        "$channel-dead-letter send"
                    )
                    assertThat(spans.map { it.traceId }.distinct()).hasSize(1)
                    assertThat(spans.toString()).doesNotContain(SECRET)
                }
            }
    }

    @Test
    fun `a received message never prints its payload`() {
        assertThat(ReceivedMessage("a-channel", "a-key", SECRET).toString()).doesNotContain(SECRET)
    }

    private fun newChannel() = "channel-${UUID.randomUUID()}"

    private fun deadLettersOf(channel: String) = recordsOf("$channel-dead-letter").map { it.value() }

    private fun recordsOf(topic: String): List<ConsumerRecord<String, String>> {
        val config = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to broker.brokersAsString,
            ConsumerConfig.GROUP_ID_CONFIG to "a-reader-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest"
        )
        return KafkaConsumer(config, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf(topic))
            consumer.poll(Duration.ofSeconds(2)).toList()
        }
    }

    private fun eventually(assertion: () -> Unit) {
        val deadline = System.currentTimeMillis() + 20_000
        while (true) {
            try {
                return assertion()
            } catch (e: AssertionError) {
                if (System.currentTimeMillis() > deadline) throw e
                Thread.sleep(100)
            }
        }
    }
}
