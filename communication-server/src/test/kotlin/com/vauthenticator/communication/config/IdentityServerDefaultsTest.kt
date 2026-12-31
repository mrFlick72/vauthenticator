package com.vauthenticator.communication.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner

/** What an installation that says nothing about the identity server gets from `application.yml`. */
class IdentityServerDefaultsTest {

    private val runner = ApplicationContextRunner()
        .withInitializer(ConfigDataApplicationContextInitializer())
        .withPropertyValues("communication.authorization-server.base-url=https://auth.example.com")

    @Test
    fun `it subscribes to identity-server-events and reads accounts from the authorization server`() {
        runner.run {
            assertThat(it.environment.getProperty("communication.identity-event-channel")).isEqualTo("identity-server-events")
            assertThat(it.environment.getProperty("communication.identity-server.base-url"))
                .isEqualTo("https://auth.example.com")
        }
    }
}
