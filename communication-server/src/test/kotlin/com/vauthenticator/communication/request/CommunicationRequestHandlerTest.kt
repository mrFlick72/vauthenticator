package com.vauthenticator.communication.request

import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.request.adapter.JsonCommunicationRequestReader
import com.vauthenticator.communication.request.domain.CommunicationRequestHandler
import com.vauthenticator.communication.request.domain.InvalidDestinationException
import com.vauthenticator.communication.sms.domain.SendSms
import com.vauthenticator.communication.template.domain.TemplateNotSetUpException
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.assertThatCode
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
class CommunicationRequestHandlerTest {

    private val sendEMail = mockk<SendEMail>()
    private val sendSms = mockk<SendSms>()
    private val now = Instant.parse("2026-12-05T10:00:00Z")
    private val uut = CommunicationRequestHandler(
        JsonCommunicationRequestReader(), sendEMail, sendSms, Clock.fixed(now, ZoneOffset.UTC)
    )

    private fun mfaEmail(validUntil: Instant = now.plusSeconds(60)) = ReceivedMessage(
        "communication-requests", "request-1",
        """{"id":"request-1","kind":"EMAIL","type":"MFA","destination":"$DESTINATION",
           "placeholders":{"mfaCode":"$SECRET_CODE"},"validUntil":"$validUntil"}"""
    )

    private fun mfaSms() = ReceivedMessage(
        "communication-requests", "request-2",
        """{"id":"request-2","kind":"SMS","type":"MFA","destination":"+39 333 1234567","placeholders":{"mfaCode":"$SECRET_CODE"}}"""
    )

    @Test
    fun `an email request is sent as an email`() {
        every { sendEMail.send(any()) } just runs

        uut.handle(mfaEmail())

        verify { sendEMail.send(match { it.destination == DESTINATION && it.placeholders["mfaCode"] == SECRET_CODE }) }
    }

    @Test
    fun `an sms request is sent as an sms`() {
        every { sendSms.send(any()) } just runs

        uut.handle(mfaSms())

        verify { sendSms.send(match { it.destination == "+39 333 1234567" }) }
    }

    @Test
    fun `a request past its deadline is dropped, not delivered and not a failure`(output: CapturedOutput) {
        assertThatCode { uut.handle(mfaEmail(validUntil = now.minusSeconds(1))) }.doesNotThrowAnyException()

        verify(exactly = 0) { sendEMail.send(any()) }
        assertThat(output).contains("request-1").contains("expired")
    }

    @Test
    fun `an invalid request is a permanent failure`() {
        assertThatThrownBy { uut.handle(ReceivedMessage("communication-requests", "k", "not json")) }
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
    fun `logs name the request, never its destination or placeholder values`(output: CapturedOutput) {
        every { sendEMail.send(any()) } just runs
        uut.handle(mfaEmail())
        uut.handle(mfaEmail(validUntil = now.minusSeconds(1)))
        every { sendEMail.send(any()) } throws TemplateNotSetUpException("the email MFA template is not set up")
        runCatching { uut.handle(mfaEmail()) }.exceptionOrNull()!!.let { println(it.message) }

        assertThat(output).contains("request-1")
        assertThat(output).doesNotContain(SECRET_CODE).doesNotContain(DESTINATION)
    }
}
