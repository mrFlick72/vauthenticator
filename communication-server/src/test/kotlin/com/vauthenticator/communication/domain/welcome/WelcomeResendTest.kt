package com.vauthenticator.communication.domain.welcome

import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.welcome.AccountNotFoundException
import com.vauthenticator.communication.domain.welcome.WelcomeResend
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
