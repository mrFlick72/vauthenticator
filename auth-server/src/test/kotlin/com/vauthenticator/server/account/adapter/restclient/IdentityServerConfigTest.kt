package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.keys.domain.KeyRepository
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings
import org.springframework.web.client.RestClient
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.util.function.Supplier

class IdentityServerConfigTest {

    private val runner = ApplicationContextRunner()
        .withInitializer { it.beanFactory.conversionService = ApplicationConversionService() }
        .withBean(RestClient.Builder::class.java, Supplier { RestClient.builder() })
        .withBean(KeyRepository::class.java, Supplier { mockk() })
        .withBean(JwtEncoder::class.java, Supplier { mockk() })
        .withBean(AuthorizationServerSettings::class.java, Supplier { AuthorizationServerSettings.builder().build() })
        .withBean(Clock::class.java, Supplier { Clock.systemUTC() })
        .withBean(ObjectMapper::class.java, Supplier { ObjectMapper() })
        .withUserConfiguration(IdentityServerConfig::class.java)

    @Test
    fun `an address is all it needs, and nobody has to answer there`() {
        runner.withPropertyValues("identity-server.base-url=http://127.0.0.1:1/").run {
            assertThat(it).hasNotFailed()
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["a.property=", "identity-server.base-url=", "identity-server.base-url= "])
    fun `without an address the start fails, and says which property is missing`(property: String) {
        runner.withPropertyValues(property).run {
            assertThat(it).hasFailed()
            assertThat(it.startupFailure).rootCause().hasMessageStartingWith("identity-server.base-url is missing")
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["identity-server:9097", "ftp://identity-server", "http://", "/internal", "not an address"])
    fun `an address that is not one fails the start`(address: String) {
        runner.withPropertyValues("identity-server.base-url=$address").run {
            assertThat(it.startupFailure).rootCause().hasMessage("identity-server.base-url is not an http or https address")
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "-1"])
    fun `no calls at all fails the start`(limit: String) {
        runner.withPropertyValues("identity-server.base-url=http://127.0.0.1:1", "identity-server.max-concurrent-calls=$limit")
            .run {
                assertThat(it.startupFailure).rootCause()
                    .hasMessage("identity-server.max-concurrent-calls must be more than zero")
            }
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "-1", "20", "21"])
    fun `slow calls that are none, or not fewer than all calls, fail the start`(limit: String) {
        runner.withPropertyValues(
            "identity-server.base-url=http://127.0.0.1:1",
            "identity-server.max-concurrent-calls=20", "identity-server.max-concurrent-slow-calls=$limit"
        ).run {
            assertThat(it.startupFailure).rootCause().hasMessage(
                "identity-server.max-concurrent-slow-calls must be more than zero and less than " +
                        "identity-server.max-concurrent-calls: they are $limit and 20"
            )
        }
    }

    @Test
    fun `30 slow calls are the default, so fewer calls in all need fewer slow ones too`() {
        val calls = runner.withPropertyValues("identity-server.base-url=http://127.0.0.1:1", "identity-server.max-concurrent-calls=30")

        calls.run { assertThat(it.startupFailure).rootCause().hasMessageEndingWith("they are 30 and 30") }
        calls.withPropertyValues("identity-server.max-concurrent-slow-calls=10").run { assertThat(it).hasNotFailed() }
    }

    @Test
    fun `a wait of nothing fails the start`() {
        listOf("connect", "read").forEach { timeout ->
            runner.withPropertyValues("identity-server.base-url=http://127.0.0.1:1", "identity-server.$timeout-timeout=0s")
                .run { assertThat(it.startupFailure).rootCause().hasMessageContaining("must be more than zero") }
        }
    }
}
