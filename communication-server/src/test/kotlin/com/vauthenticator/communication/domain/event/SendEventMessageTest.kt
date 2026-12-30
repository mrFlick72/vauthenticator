package com.vauthenticator.communication.domain.event

import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.message.InvalidDestinationException
import com.vauthenticator.communication.domain.message.UndeliverableException
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private const val SECRET_CODE = "987654"
private const val DESTINATION = "jane.doe@example.com"

@ExtendWith(OutputCaptureExtension::class)
class SendEventMessageTest {

    private val sendEMail = mockk<SendEMail>()
    private val sendSms = mockk<SendSms>()
    private val now = Instant.parse("2026-12-05T10:00:00Z")
    private val uut = SendEventMessage(sendEMail, sendSms, Clock.fixed(now, ZoneOffset.UTC))

    private fun mfaChallenge(
        mfaMethod: String, mfaChannel: String, validUntil: Instant = now.plusSeconds(60), id: String = "event-1"
    ) = AuthorizationServerEvent(
        id = id,
        type = "MfaChallengeIssued",
        account = mapOf("email" to DESTINATION),
        data = mapOf("mfaMethod" to mfaMethod, "mfaChannel" to mfaChannel, "validUntil" to validUntil.toString()),
        secret = mapOf("mfaCode" to SECRET_CODE)
    )

    private fun mfaEmail(validUntil: Instant = now.plusSeconds(60)) = mfaChallenge("EMAIL_MFA_METHOD", DESTINATION, validUntil)
    private fun mfaSms() = mfaChallenge("SMS_MFA_METHOD", "+39 333 1234567")

    @Test
    fun `an MFA challenge on an email device is sent as an email`() {
        every { sendEMail.execute(any()) } just runs

        uut.execute(mfaEmail())

        verify { sendEMail.execute(match { it.destination == DESTINATION && it.placeholders["mfaCode"] == SECRET_CODE }) }
    }

    @Test
    fun `an MFA challenge on an SMS device is sent as an SMS`() {
        every { sendSms.execute(any()) } just runs

        uut.execute(mfaSms())

        verify { sendSms.execute(match { it.destination == "+39 333 1234567" }) }
    }

    @Test
    fun `an event this server does not react to is let go, neither sent nor a failure`() {
        assertThatCode {
            uut.execute(AuthorizationServerEvent("event-2", "PasswordChanged", emptyMap(), emptyMap(), emptyMap()))
        }.doesNotThrowAnyException()

        verify(exactly = 0) { sendEMail.execute(any()) }
        verify(exactly = 0) { sendSms.execute(any()) }
    }

    @Test
    fun `a message past its deadline is dropped, not delivered and not a failure`(output: CapturedOutput) {
        assertThatCode { uut.execute(mfaEmail(validUntil = now.minusSeconds(1))) }.doesNotThrowAnyException()

        verify(exactly = 0) { sendEMail.execute(any()) }
        assertThat(output).contains("event-1").contains("expired")
    }

    @Test
    fun `an invalid event, a template that is not set up and an invalid destination are undeliverable`() {
        assertThatThrownBy { uut.execute(mfaChallenge("CARRIER_PIGEON", DESTINATION)) }
            .isInstanceOf(UndeliverableException::class.java)

        every { sendEMail.execute(any()) } throws TemplateNotSetUpException("the email MFA template is not set up")
        assertThatThrownBy { uut.execute(mfaEmail()) }.isInstanceOf(UndeliverableException::class.java)

        every { sendSms.execute(any()) } throws InvalidDestinationException("the phone number was refused")
        assertThatThrownBy { uut.execute(mfaSms()) }.isInstanceOf(UndeliverableException::class.java)
    }

    @Test
    fun `any other failure is left as it is, to be retried`() {
        every { sendEMail.execute(any()) } throws IllegalStateException("the SMTP server is down")

        assertThatThrownBy { uut.execute(mfaEmail()) }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `logs name the event, never its destination or secret`(output: CapturedOutput) {
        every { sendEMail.execute(any()) } just runs
        uut.execute(mfaEmail())
        uut.execute(mfaEmail(validUntil = now.minusSeconds(1)))

        assertThat(output).contains("event-1").contains("delivered").contains("expired")
        assertThat(output).doesNotContain(SECRET_CODE).doesNotContain(DESTINATION)
    }

    @Test
    fun `an event id cannot forge a log line`(output: CapturedOutput) {
        every { sendEMail.execute(any()) } just runs

        uut.execute(mfaChallenge("EMAIL_MFA_METHOD", DESTINATION, id = "event-1\nforged line"))

        assertThat(output.out.lines()).noneMatch { it.startsWith("forged line") }
    }
}
