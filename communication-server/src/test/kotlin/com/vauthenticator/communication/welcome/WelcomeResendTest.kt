package com.vauthenticator.communication.welcome

import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.message.domain.EMailMessage
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.welcome.domain.AccountNotFoundException
import com.vauthenticator.communication.welcome.domain.WelcomeResend
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class WelcomeResendTest {

    private val sendEMail = mockk<SendEMail>()
    private val account = mapOf("email" to "jane@example.com", "firstName" to "Jane", "lastName" to "Doe")

    @Test
    fun `the welcome email is sent to the account, rendered with the values the authorization server has`() {
        every { sendEMail.send(any()) } just runs

        WelcomeResend({ account.takeIf { _ -> it == "jane@example.com" } }, sendEMail) { "message-1" }
            .resendTo("jane@example.com")

        verify { sendEMail.send(EMailMessage("message-1", EMailType.WELCOME, "jane@example.com", account)) }
    }

    @Test
    fun `an unknown account is not found and nothing is sent`() {
        assertThatThrownBy { WelcomeResend({ null }, sendEMail) { "message-1" }.resendTo("nobody@example.com") }
            .isInstanceOf(AccountNotFoundException::class.java)

        verify(exactly = 0) { sendEMail.send(any()) }
    }
}
