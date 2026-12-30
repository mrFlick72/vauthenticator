package com.vauthenticator.communication.domain.welcome

import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.welcome.AccountNotFoundException
import com.vauthenticator.communication.domain.welcome.ResendWelcome
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class ResendWelcomeTest {

    private val sendEMail = mockk<SendEMail>()
    private val account = mapOf("email" to "jane@example.com", "firstName" to "Jane", "lastName" to "Doe")

    @Test
    fun `the welcome email is sent to the account, rendered with the values the authorization server has`() {
        every { sendEMail.execute(any()) } just runs

        ResendWelcome({ account.takeIf { _ -> it == "jane@example.com" } }, sendEMail) { "message-1" }
            .execute("jane@example.com")

        verify { sendEMail.execute(EMailMessage("message-1", EMailType.WELCOME, "jane@example.com", account)) }
    }

    @Test
    fun `an unknown account is not found and nothing is sent`() {
        assertThatThrownBy { ResendWelcome({ null }, sendEMail) { "message-1" }.execute("nobody@example.com") }
            .isInstanceOf(AccountNotFoundException::class.java)

        verify(exactly = 0) { sendEMail.execute(any()) }
    }
}
