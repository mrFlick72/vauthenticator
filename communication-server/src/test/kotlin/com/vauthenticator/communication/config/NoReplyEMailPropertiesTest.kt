package com.vauthenticator.communication.config

import com.vauthenticator.communication.domain.email.NoReplyEMailConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner

class NoReplyEMailPropertiesTest {

    @EnableConfigurationProperties(NoReplyEMailProperties::class)
    private class Properties

    private val runner = ApplicationContextRunner().withUserConfiguration(Properties::class.java)

    @Test
    fun `the keys are the ones the authorization server used`() {
        runner.withPropertyValues(
            "no-reply.email.from=no-reply@example.com",
            "no-reply.email.welcomeEMailSubject=welcome",
            "no-reply.email.verificationEMailSubject=verify",
            "no-reply.email.resetPasswordEMailSubject=reset",
            "no-reply.email.mfaEMailSubject=your code"
        ).run {
            assertThat(it.getBean(NoReplyEMailProperties::class.java).toDomain())
                .isEqualTo(NoReplyEMailConfiguration("no-reply@example.com", "welcome", "verify", "reset", "your code"))
        }
    }

    @Test
    fun `a key that is not set is empty`() {
        runner.run {
            assertThat(it.getBean(NoReplyEMailProperties::class.java).toDomain())
                .isEqualTo(NoReplyEMailConfiguration("", "", "", "", ""))
        }
    }
}
