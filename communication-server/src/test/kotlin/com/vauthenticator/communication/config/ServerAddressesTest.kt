package com.vauthenticator.communication.config

import com.vauthenticator.communication.domain.email.SendEMail
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientAutoConfiguration
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository

/** What `application.yml` gives an installation, and what it asks for. */
class ServerAddressesTest {

    private val runner = ApplicationContextRunner()
        .withInitializer(ConfigDataApplicationContextInitializer())
        .withPropertyValues("communication.authorization-server.base-url=https://auth.example.com")

    @Test
    fun `it subscribes to identity-server-events`() {
        runner.run {
            assertThat(it.environment.getProperty("communication.identity-event-channel")).isEqualTo("identity-server-events")
        }
    }

    @Test
    fun `its token comes from the authorization server`() {
        runner
            .withConfiguration(AutoConfigurations.of(OAuth2ClientAutoConfiguration::class.java))
            .run {
                val registration = it.getBean(ClientRegistrationRepository::class.java)
                    .findByRegistrationId(AUTHORIZATION_SERVER_REGISTRATION)
                assertThat(registration?.providerDetails?.tokenUri).isEqualTo("https://auth.example.com/oauth2/token")
            }
    }

    @Test
    fun `it does not start without the identity server's address`() {
        doesNotStart(runner)
    }

    @Test
    fun `it does not start with a blank address of the identity server`() {
        doesNotStart(runner.withPropertyValues("communication.identity-server.base-url=  "))
        doesNotStart(runner.withPropertyValues("communication.identity-server.base-url="))
    }

    private fun doesNotStart(runner: ApplicationContextRunner) {
        runner
            .withConfiguration(
                AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration::class.java,
                    OAuth2ClientAutoConfiguration::class.java,
                    RestClientAutoConfiguration::class.java
                )
            )
            .withUserConfiguration(WelcomeConfig::class.java)
            .withBean(SendEMail::class.java, { mockk() })
            .run {
                assertThat(it).hasFailed()
                assertThat(it.startupFailure).rootCause().hasMessageContaining("communication.identity-server.base-url")
            }
    }
}
