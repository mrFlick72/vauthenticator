package com.vauthenticator.communication.sms

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.request.domain.InvalidDestinationException
import com.vauthenticator.communication.request.domain.SmsRequest
import com.vauthenticator.communication.sms.adapter.SnsSmsDelivery
import com.vauthenticator.communication.sms.domain.SendSms
import com.vauthenticator.communication.template.adapter.JinjavaTemplateRenderer
import com.vauthenticator.communication.template.domain.SmsTemplate
import com.vauthenticator.communication.template.domain.SmsType
import com.vauthenticator.communication.template.domain.TemplateRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import software.amazon.awssdk.services.sns.SnsClient
import software.amazon.awssdk.services.sns.model.InvalidParameterException
import software.amazon.awssdk.services.sns.model.PublishRequest
import software.amazon.awssdk.services.sns.model.PublishResponse
import software.amazon.awssdk.services.sns.model.ThrottledException

class SendSmsTest {

    private val templateRepository = mockk<TemplateRepository>()
    private val snsClient = mockk<SnsClient>()
    private val request = SmsRequest("1", SmsType.MFA, "+39 333 1234567", null, mapOf("mfaCode" to "123456"), null)

    private fun sendSms() = SendSms(templateRepository, JinjavaTemplateRenderer(Jinjava()), SnsSmsDelivery(snsClient))

    @Test
    fun `an sms is rendered from its template and published to the number without spaces`() {
        every { templateRepository.smsTemplateFor(SmsType.MFA) } returns
                SmsTemplate(SmsType.MFA, "your code is {{ mfaCode }}, sent to {{ phone }}")
        val published = slot<PublishRequest>()
        every { snsClient.publish(capture(published)) } returns PublishResponse.builder().build()

        sendSms().send(request)

        assertThat(published.captured.phoneNumber()).isEqualTo("+393331234567")
        assertThat(published.captured.message()).isEqualTo("your code is 123456, sent to +39 333 1234567")
    }

    @Test
    fun `a number SNS refuses is an invalid destination`() {
        every { templateRepository.smsTemplateFor(SmsType.MFA) } returns SmsTemplate(SmsType.MFA, "{{ mfaCode }}")
        every { snsClient.publish(any<PublishRequest>()) } throws
                InvalidParameterException.builder().message("Invalid parameter: PhoneNumber").build()

        assertThatThrownBy { sendSms().send(request) }.isInstanceOf(InvalidDestinationException::class.java)
    }

    @Test
    fun `throttling is not an invalid destination, so it is retried`() {
        every { templateRepository.smsTemplateFor(SmsType.MFA) } returns SmsTemplate(SmsType.MFA, "{{ mfaCode }}")
        every { snsClient.publish(any<PublishRequest>()) } throws ThrottledException.builder().message("slow down").build()

        assertThatThrownBy { sendSms().send(request) }.isInstanceOf(ThrottledException::class.java)
    }
}
