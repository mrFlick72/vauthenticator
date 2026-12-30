package com.vauthenticator.communication.adapter.event.messaging

import com.vauthenticator.communication.domain.event.InvalidEventException
import com.vauthenticator.communication.domain.event.SendEventMessage
import com.vauthenticator.communication.domain.message.InvalidDestinationException
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val SECRET_CODE = "987654"
private const val DESTINATION = "jane.doe@example.com"
private const val CHANNEL = "authorization-server-events"

class AuthorizationServerEventListenerTest {

    private val sendEventMessage = mockk<SendEventMessage>()
    private val uut = AuthorizationServerEventListener(JsonAuthorizationServerEventReader(), sendEventMessage)

    private val mfaChallenge = ReceivedMessage(
        CHANNEL, "event-1",
        """{"id":"event-1","type":"MfaChallengeIssued","principal":"$DESTINATION",
           "data":{"account":{"email":"$DESTINATION"},"mfaMethod":"EMAIL_MFA_METHOD","mfaChannel":"$DESTINATION"},
           "secret":{"mfaCode":"$SECRET_CODE"}}"""
    )

    @Test
    fun `the event is read and its message sent`() {
        every { sendEventMessage.execute(any()) } just runs

        uut.handle(mfaChallenge)

        verify {
            sendEventMessage.execute(match {
                it.id == "event-1" && it.type == "MfaChallengeIssued" && it.secret["mfaCode"] == SECRET_CODE
            })
        }
    }

    @Test
    fun `a payload that is not an event is a permanent failure`() {
        assertThatThrownBy { uut.handle(ReceivedMessage(CHANNEL, "k", "not json")) }
            .isInstanceOf(PermanentFailure::class.java)

        verify(exactly = 0) { sendEventMessage.execute(any()) }
    }

    @Test
    fun `an invalid event is a permanent failure`() {
        every { sendEventMessage.execute(any()) } throws InvalidEventException("missing values: [mfaCode]")

        assertThatThrownBy { uut.handle(mfaChallenge) }.isInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `a template that is not set up is a permanent failure`() {
        every { sendEventMessage.execute(any()) } throws TemplateNotSetUpException("the email MFA template is not set up")

        assertThatThrownBy { uut.handle(mfaChallenge) }.isInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `an invalid destination is a permanent failure`() {
        every { sendEventMessage.execute(any()) } throws InvalidDestinationException("the phone number was refused")

        assertThatThrownBy { uut.handle(mfaChallenge) }.isInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `any other failure is left to be retried`() {
        every { sendEventMessage.execute(any()) } throws IllegalStateException("the SMTP server is down")

        assertThatThrownBy { uut.handle(mfaChallenge) }
            .isInstanceOf(IllegalStateException::class.java)
            .isNotInstanceOf(PermanentFailure::class.java)
    }

    @Test
    fun `a permanent failure names the event, never its destination or secret`() {
        every { sendEventMessage.execute(any()) } throws TemplateNotSetUpException("the email MFA template is not set up")

        val failure = runCatching { uut.handle(mfaChallenge) }.exceptionOrNull()!!

        assertThat(failure.message).contains("event-1").contains("MfaChallengeIssued").contains("not set up")
        assertThat(failure.message).doesNotContain(SECRET_CODE).doesNotContain(DESTINATION)
    }
}
