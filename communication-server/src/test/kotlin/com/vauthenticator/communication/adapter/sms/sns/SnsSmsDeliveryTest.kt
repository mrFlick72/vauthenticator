package com.vauthenticator.communication.adapter.sms.sns

import com.vauthenticator.communication.domain.message.InvalidDestinationException
import com.vauthenticator.communication.domain.sms.Sms
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import software.amazon.awssdk.services.sns.SnsClient
import software.amazon.awssdk.services.sns.model.InvalidParameterException
import software.amazon.awssdk.services.sns.model.InvalidParameterValueException
import software.amazon.awssdk.services.sns.model.PublishRequest
import software.amazon.awssdk.services.sns.model.PublishResponse
import software.amazon.awssdk.services.sns.model.ThrottledException

/** The client is a mock: what matters is how SNS's errors are told apart, which an emulator does not reproduce. */
class SnsSmsDeliveryTest {

    private val snsClient = mockk<SnsClient>()
    private val uut = SnsSmsDelivery(snsClient)
    private val sms = Sms("+393331234567", "your code is 123456")

    @Test
    fun `an sms is published to its number`() {
        val published = slot<PublishRequest>()
        every { snsClient.publish(capture(published)) } returns PublishResponse.builder().build()

        uut.deliver(sms)

        assertThat(published.captured.phoneNumber()).isEqualTo("+393331234567")
        assertThat(published.captured.message()).isEqualTo("your code is 123456")
    }

    @Test
    fun `a number SNS refuses is an invalid destination`() {
        listOf(
            InvalidParameterException.builder().message("Invalid parameter: PhoneNumber").build(),
            InvalidParameterValueException.builder().message("Invalid parameter: PhoneNumber").build()
        ).forEach {
            every { snsClient.publish(any<PublishRequest>()) } throws it

            assertThatThrownBy { uut.deliver(sms) }.isInstanceOf(InvalidDestinationException::class.java)
        }
    }

    @Test
    fun `throttling is not an invalid destination, so it is retried`() {
        every { snsClient.publish(any<PublishRequest>()) } throws ThrottledException.builder().message("slow down").build()

        assertThatThrownBy { uut.deliver(sms) }.isInstanceOf(ThrottledException::class.java)
    }
}
