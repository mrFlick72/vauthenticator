package com.vauthenticator.communication.domain.event

import com.vauthenticator.communication.adapter.event.messaging.JsonAuthorizationServerEventReader
import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.event.AuthorizationServerEventHandler
import com.vauthenticator.communication.domain.message.InvalidDestinationException
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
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
private const val CHANNEL = "authorization-server-events"

@ExtendWith(OutputCaptureExtension::class)
class AuthorizationServerEventHandlerTest {

    private val sendEMail = mockk<SendEMail>()
    private val sendSms = mockk<SendSms>()
    private val now = Instant.parse("2026-12-05T10:00:00Z")
    private val uut = AuthorizationServerEventHandler(
        JsonAuthorizationServerEventReader(), sendEMail, sendSms, Clock.fixed(now, ZoneOffset.UTC)
    )

    private fun mfaChallenge(mfaMethod: String, mfaChannel: String, validUntil: Instant = now.plusSeconds(60)) =
        ReceivedMessage(
            CHANNEL, "event-1",
            """{"id":"event-1","type":"MfaChallengeIssued","principal":"$DESTINATION",
               "data":{"account":{"email":"$DESTINATION"},"mfaMethod":"$mfaMethod","mfaChannel":"$mfaChannel","validUntil":"$validUntil"},
               "secret":{"mfaCode":"$SECRET_CODE"}}"""
        )

    private fun mfaEmail(validUntil: Instant = now.plusSeconds(60)) = mfaChallenge("EMAIL_MFA_METHOD", DESTINATION, validUntil)
    private fun mfaSms() = mfaChallenge("SMS_MFA_METHOD", "+39 333 1234567")

    @Test
    fun `an MFA challenge on an email device is sent as an email`() {
        every { sendEMail.send(any()) } just runs

        uut.handle(mfaEmail())

        verify { sendEMail.send(match { it.destination == DESTINATION && it.placeholders["mfaCode"] == SECRET_CODE }) }
    }

    @Test
    fun `an MFA challenge on an SMS device is sent as an SMS`() {
        every { sendSms.send(any()) } just runs

        uut.handle(mfaSms())

        verify { sendSms.send(match { it.destination == "+39 333 1234567" }) }
    }

    @Test
    fun `an event this server does not react to is let go, neither sent nor a failure`() {
        assertThatCode {
            uut.handle(ReceivedMessage(CHANNEL, "event-2", """{"id":"event-2","type":"PasswordChanged","data":{}}"""))
        }.doesNotThrowAnyException()

        verify(exactly = 0) { sendEMail.send(any()) }
        verify(exactly = 0) { sendSms.send(any()) }
    }

    @Test
    fun `a message past its deadline is dropped, not delivered and not a failure`(output: CapturedOutput) {
        assertThatCode { uut.handle(mfaEmail(validUntil = now.minusSeconds(1))) }.doesNotThrowAnyException()

        verify(exactly = 0) { sendEMail.send(any()) }
        assertThat(output).contains("event-1").contains("expired")
    }

    @Test
    fun `an invalid event is a permanent failure`() {
        assertThatThrownBy { uut.handle(ReceivedMessage(CHANNEL, "k", "not json")) }
            .isInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `a template that is not set up is a permanent failure`() {
        every { sendEMail.send(any()) } throws TemplateNotSetUpException("the email MFA template is not set up")

        assertThatThrownBy { uut.handle(mfaEmail()) }.isInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `an invalid destination is a permanent failure`() {
        every { sendSms.send(any()) } throws InvalidDestinationException("the phone number was refused")

        assertThatThrownBy { uut.handle(mfaSms()) }.isInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `any other failure is left to be retried`() {
        every { sendEMail.send(any()) } throws IllegalStateException("the SMTP server is down")

        assertThatThrownBy { uut.handle(mfaEmail()) }
            .isInstanceOf(IllegalStateException::class.java)
            .isNotInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `logs name the event, never its destination or secret`(output: CapturedOutput) {
        every { sendEMail.send(any()) } just runs
        uut.handle(mfaEmail())
        uut.handle(mfaEmail(validUntil = now.minusSeconds(1)))
        every { sendEMail.send(any()) } throws TemplateNotSetUpException("the email MFA template is not set up")
        runCatching { uut.handle(mfaEmail()) }.exceptionOrNull()!!.let { println(it.message) }

        assertThat(output).contains("event-1")
        assertThat(output).doesNotContain(SECRET_CODE).doesNotContain(DESTINATION)
    }
}
