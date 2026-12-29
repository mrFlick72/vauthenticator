package com.vauthenticator.communication.adapter.email.javamail

import com.icegreen.greenmail.junit5.GreenMailExtension
import com.icegreen.greenmail.util.ServerSetupTest
import com.vauthenticator.communication.domain.email.EMail
import com.vauthenticator.communication.domain.message.InvalidDestinationException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.springframework.mail.javamail.JavaMailSenderImpl

class JavaMailEMailDeliveryTest {

    @RegisterExtension
    val greenMail: GreenMailExtension = GreenMailExtension(ServerSetupTest.SMTP).withPerMethodLifecycle(true)

    private fun delivery(port: Int = greenMail.smtp.port) =
        JavaMailEMailDelivery(JavaMailSenderImpl().apply { host = "127.0.0.1"; this.port = port })

    @Test
    fun `an email is delivered as HTML`() {
        delivery().deliver(
            EMail("jane@example.com", "no-reply@example.com", "reset", "hi Jane, <a href='https://auth/reset/t'>here</a>")
        )

        val mail = greenMail.receivedMessages.single()
        assertThat(mail.allRecipients.single().toString()).isEqualTo("jane@example.com")
        assertThat(mail.from.single().toString()).isEqualTo("no-reply@example.com")
        assertThat(mail.subject).isEqualTo("reset")
        assertThat(mail.contentType).startsWith("text/html")
        assertThat(mail.content.toString().trim()).isEqualTo("hi Jane, <a href='https://auth/reset/t'>here</a>")
    }

    @Test
    fun `a malformed address is an invalid destination`() {
        assertThatThrownBy { delivery().deliver(EMail("not an address@@", "no-reply@example.com", "s", "b")) }
            .isInstanceOf(InvalidDestinationException::class.java)
    }

    @Test
    fun `an unreachable SMTP server is not an invalid destination, so it is retried`() {
        assertThatThrownBy { delivery(port = 1).deliver(EMail("jane@example.com", "no-reply@example.com", "s", "b")) }
            .isNotInstanceOf(InvalidDestinationException::class.java)
    }
}
