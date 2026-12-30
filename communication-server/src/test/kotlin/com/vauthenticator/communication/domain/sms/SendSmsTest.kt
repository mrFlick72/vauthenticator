package com.vauthenticator.communication.domain.sms

import com.vauthenticator.communication.domain.message.SmsMessage
import com.vauthenticator.communication.domain.template.SmsTemplate
import com.vauthenticator.communication.domain.template.SmsType
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SendSmsTest {

    private val templateRepository = mockk<TemplateRepository>()
    private val renderer = TemplateRenderer { template, placeholders -> "$template with ${placeholders.toSortedMap()}" }
    private val delivered = mutableListOf<Sms>()
    private val uut = SendSms(templateRepository, renderer) { delivered.add(it) }

    @Test
    fun `an sms is rendered from its template and sent to the number without spaces`() {
        every { templateRepository.smsTemplateFor(SmsType.MFA) } returns SmsTemplate(SmsType.MFA, "your code")

        uut.execute(SmsMessage("1", SmsType.MFA, "+39 333 1234567", mapOf("mfaCode" to "123456")))

        assertThat(delivered)
            .containsExactly(Sms("+393331234567", "your code with {mfaCode=123456, phone=+39 333 1234567}"))
    }
}
