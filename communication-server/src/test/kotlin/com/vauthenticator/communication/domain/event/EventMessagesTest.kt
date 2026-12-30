package com.vauthenticator.communication.domain.event

import com.vauthenticator.communication.domain.event.AuthorizationServerEvent
import com.vauthenticator.communication.domain.event.EventMessages
import com.vauthenticator.communication.domain.event.InvalidEventException
import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.message.SmsMessage
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant

class EventMessagesTest {

    private val account = mapOf("email" to "jane@example.com", "firstName" to "Jane", "phone" to "+39 333 0000000")
    private val validUntil = "2026-12-05T10:15:30Z"

    private fun event(type: String, data: Map<String, Any> = emptyMap(), secret: Map<String, Any> = emptyMap()) =
        AuthorizationServerEvent("e-1", type, account, data, secret)

    @Test
    fun `a sign-up is welcomed at the account's email, with no deadline`() {
        assertThat(EventMessages.messageFor(event("AccountSignedUp")))
            .isEqualTo(EMailMessage("e-1", EMailType.WELCOME, "jane@example.com", account))
    }

    @Test
    fun `an email verification challenge sends its link, valid until the event says`() {
        val message = EventMessages.messageFor(
            event(
                "EmailVerificationChallengeIssued",
                mapOf("validUntil" to validUntil),
                mapOf("verificationEMailLink" to "https://auth/email-verify/t")
            )
        )

        assertThat(message).isEqualTo(
            EMailMessage(
                "e-1", EMailType.EMAIL_VERIFICATION, "jane@example.com",
                account + ("verificationEMailLink" to "https://auth/email-verify/t"), Instant.parse(validUntil)
            )
        )
    }

    @Test
    fun `a reset password challenge sends its link`() {
        val message = EventMessages.messageFor(
            event("ResetPasswordChallengeIssued", mapOf("validUntil" to validUntil), mapOf("resetPasswordLink" to "https://auth/reset/t"))
        ) as EMailMessage

        assertThat(message.emailType).isEqualTo(EMailType.RESET_PASSWORD)
        assertThat(message.placeholders["resetPasswordLink"]).isEqualTo("https://auth/reset/t")
    }

    @Test
    fun `an MFA challenge on an email device is an email to its MFA Channel`() {
        val message = EventMessages.messageFor(
            event(
                "MfaChallengeIssued",
                mapOf("mfaMethod" to "EMAIL_MFA_METHOD", "mfaChannel" to "jane.mfa@example.com", "validUntil" to validUntil),
                mapOf("mfaCode" to "123456")
            )
        ) as EMailMessage

        assertThat(message.emailType).isEqualTo(EMailType.MFA)
        assertThat(message.destination).isEqualTo("jane.mfa@example.com")
        assertThat(message.placeholders["email"]).isEqualTo("jane.mfa@example.com")
        assertThat(message.placeholders["mfaCode"]).isEqualTo("123456")
    }

    @Test
    fun `an MFA challenge on an SMS device is an SMS to its MFA Channel`() {
        val message = EventMessages.messageFor(
            event(
                "MfaChallengeIssued",
                mapOf("mfaMethod" to "SMS_MFA_METHOD", "mfaChannel" to "+39 333 1234567", "validUntil" to validUntil),
                mapOf("mfaCode" to "123456")
            )
        ) as SmsMessage

        assertThat(message.smsType).isEqualTo(SmsType.MFA)
        assertThat(message.destination).isEqualTo("+39 333 1234567")
        assertThat(message.placeholders["phone"]).isEqualTo("+39 333 1234567")
    }

    @Test
    fun `an event this server does not react to calls for no message`() {
        assertThat(EventMessages.messageFor(event("PasswordChanged"))).isNull()
    }

    @Test
    fun `a challenge without what must be proven, or without its MFA Method, is invalid`() {
        listOf(
            event("ResetPasswordChallengeIssued", mapOf("validUntil" to validUntil)),
            event("MfaChallengeIssued", mapOf("mfaChannel" to "+39 333 1234567"), mapOf("mfaCode" to "1")),
            event("MfaChallengeIssued", mapOf("mfaMethod" to "PIGEON", "mfaChannel" to "x"), mapOf("mfaCode" to "1"))
        ).forEach {
            assertThatThrownBy { EventMessages.messageFor(it) }.isInstanceOf(InvalidEventException::class.java)
        }
    }
}
