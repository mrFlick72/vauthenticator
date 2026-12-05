package com.vauthenticator.communication.email

import com.hubspot.jinjava.Jinjava
import com.icegreen.greenmail.junit5.GreenMailExtension
import com.icegreen.greenmail.util.ServerSetupTest
import com.vauthenticator.communication.email.adapter.JavaMailEMailDelivery
import com.vauthenticator.communication.email.domain.EMail
import com.vauthenticator.communication.email.domain.NoReplyEMailConfiguration
import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.request.domain.EMailRequest
import com.vauthenticator.communication.request.domain.InvalidDestinationException
import com.vauthenticator.communication.template.adapter.JinjavaTemplateRenderer
import com.vauthenticator.communication.template.domain.EMailTemplate
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.TemplateRepository
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.springframework.mail.javamail.JavaMailSenderImpl

class SendEMailTest {

    @RegisterExtension
    val greenMail: GreenMailExtension = GreenMailExtension(ServerSetupTest.SMTP).withPerMethodLifecycle(true)

    private val templateRepository = mockk<TemplateRepository>()
    private val noReply = NoReplyEMailConfiguration(
        from = "no-reply@example.com",
        welcomeEMailSubject = "welcome",
        verificationEMailSubject = "verify",
        resetPasswordEMailSubject = "reset",
        mfaEMailSubject = "your code"
    )

    private fun javaMail(port: Int = greenMail.smtp.port) =
        JavaMailSenderImpl().apply { host = "127.0.0.1"; this.port = port }

    private fun sendEMail() =
        SendEMail(templateRepository, JinjavaTemplateRenderer(Jinjava()), noReply, JavaMailEMailDelivery(javaMail()))

    @Test
    fun `an email is rendered from its template and sent from the no-reply address with its type's subject`() {
        every { templateRepository.emailTemplateFor(EMailType.RESET_PASSWORD) } returns EMailTemplate(
            EMailType.RESET_PASSWORD,
            "hi {{ firstName }} {{ lastName }}, reset your password <a href='{{ resetPasswordLink }}'>here</a>"
        )

        sendEMail().send(
            EMailRequest(
                "1", EMailType.RESET_PASSWORD, "jane@example.com", null,
                mapOf("firstName" to "Jane", "lastName" to "Doe", "resetPasswordLink" to "https://auth/reset/t"),
                null
            )
        )

        val mail = greenMail.receivedMessages.single()
        assertThat(mail.allRecipients.single().toString()).isEqualTo("jane@example.com")
        assertThat(mail.from.single().toString()).isEqualTo("no-reply@example.com")
        assertThat(mail.subject).isEqualTo("reset")
        assertThat(mail.content.toString().trim())
            .isEqualTo("hi Jane Doe, reset your password <a href='https://auth/reset/t'>here</a>")
    }

    @Test
    fun `the destination is the email placeholder the welcome template uses`() {
        every { templateRepository.emailTemplateFor(EMailType.WELCOME) } returns
                EMailTemplate(EMailType.WELCOME, "login with {{ email }}")

        sendEMail().send(EMailRequest("1", EMailType.WELCOME, "jane@example.com", null, emptyMap(), null))

        assertThat(greenMail.receivedMessages.single().content.toString().trim()).isEqualTo("login with jane@example.com")
    }

    @Test
    fun `a template can use every placeholder type the account sends`() {
        every { templateRepository.emailTemplateFor(EMailType.WELCOME) } returns EMailTemplate(
            EMailType.WELCOME,
            "{% if enabled %}enabled{% endif %}:{% for a in authorities %}{{ a }} {% endfor %}"
        )

        sendEMail().send(
            EMailRequest(
                "1", EMailType.WELCOME, "jane@example.com", null,
                mapOf("enabled" to true, "authorities" to listOf("ROLE_USER", "VAUTHENTICATOR_ADMIN")), null
            )
        )

        assertThat(greenMail.receivedMessages.single().content.toString().trim())
            .isEqualTo("enabled:ROLE_USER VAUTHENTICATOR_ADMIN")
    }

    @Test
    fun `a malformed address is an invalid destination`() {
        assertThatThrownBy {
            JavaMailEMailDelivery(javaMail()).deliver(EMail("not an address@@", "no-reply@example.com", "s", "b"))
        }.isInstanceOf(InvalidDestinationException::class.java)
    }

    @Test
    fun `an unreachable SMTP server is not an invalid destination, so it is retried`() {
        assertThatThrownBy {
            JavaMailEMailDelivery(javaMail(port = 1)).deliver(EMail("jane@example.com", "no-reply@example.com", "s", "b"))
        }.isNotInstanceOf(InvalidDestinationException::class.java)
    }
}
