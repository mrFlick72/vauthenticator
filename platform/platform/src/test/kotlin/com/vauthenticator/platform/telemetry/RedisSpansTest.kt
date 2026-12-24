package com.vauthenticator.platform.telemetry

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration
import org.springframework.boot.data.redis.autoconfigure.observation.LettuceObservationAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.data.redis.core.StringRedisTemplate

private const val KEY = "session:a-session-id"

/** Expects Redis on localhost:6379, as the cache's tests do. */
class RedisSpansTest {

    @Test
    fun `a Redis command is a span of the request that sends it, without its key`() {
        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(DataRedisAutoConfiguration::class.java, LettuceObservationAutoConfiguration::class.java)
            )
            .withTelemetry()
            .run { context ->
                val redis = context.getBean(StringRedisTemplate::class.java)
                val registry = context.getBean(ObservationRegistry::class.java)
                Observation.createNotStarted("a request", registry).observe {
                    redis.opsForValue().get(KEY)
                }

                val spans = context.exportedSpans()
                val request = spans.single { it.name == "a request" }
                val command = spans.single { it.name == "get" }
                assertThat(command.parentSpanId).isEqualTo(request.spanId)
                assertThat(command.attributes.asMap().mapKeys { it.key.key }).containsEntry("db.system", "redis")
                assertThat(spans.toString()).doesNotContain(KEY)
            }
    }
}
