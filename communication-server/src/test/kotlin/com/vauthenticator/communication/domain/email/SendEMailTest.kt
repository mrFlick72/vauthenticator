package com.vauthenticator.communication.domain.email

import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SendEMailTest {

    private val templateRepository = mockk<TemplateRepository>()
    private val renderer = TemplateRenderer { template, placeholders -> "$template with ${placeholders.toSortedMap()}" }
    private val delivered = mutableListOf<EMail>()
    private val noReply = NoReplyEMailConfiguration(
        from = "no-reply@example.com",
        welcomeEMailSubject = "welcome",
        verificationEMailSubject = "verify",
        resetPasswordEMailSubject = "reset",
        mfaEMailSubject = "your code"
    )
    private val uut = SendEMail(templateRepository, renderer, noReply) { delivered.add(it) }

    @Test
    fun `an email is rendered from its template and sent from the no-reply address with its type's subject`() {
        val subjects = mapOf(
            EMailType.WELCOME to "welcome",
            EMailType.EMAIL_VERIFICATION to "verify",
            EMailType.RESET_PASSWORD to "reset",
            EMailType.MFA to "your code"
        )
        assertThat(subjects.keys).containsExactlyInAnyOrderElementsOf(EMailType.entries)

        subjects.forEach { (type, subject) ->
            every { templateRepository.emailTemplateFor(type) } returns EMailTemplate(type, "the $type template")

            uut.execute(EMailMessage("1", type, "jane@example.com", mapOf("firstName" to "Jane")))

            assertThat(delivered.last()).isEqualTo(
                EMail(
                    to = "jane@example.com",
                    from = "no-reply@example.com",
                    subject = subject,
                    htmlBody = "the $type template with {email=jane@example.com, firstName=Jane}"
                )
            )
        }
    }

    @Test
    fun `the destination is the email placeholder, unless the message has its own`() {
        every { templateRepository.emailTemplateFor(EMailType.WELCOME) } returns EMailTemplate(EMailType.WELCOME, "t")

        uut.execute(EMailMessage("1", EMailType.WELCOME, "jane@example.com", emptyMap()))
        uut.execute(EMailMessage("2", EMailType.WELCOME, "jane@example.com", mapOf("email" to "account@example.com")))

        assertThat(delivered.map { it.htmlBody })
            .containsExactly("t with {email=jane@example.com}", "t with {email=account@example.com}")
        assertThat(delivered.map { it.to }).containsOnly("jane@example.com")
    }
}
