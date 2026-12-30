package com.vauthenticator.communication.domain.template

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Test

class SetUpDefaultTemplatesTest {

    private val templateRepository = mockk<TemplateRepository>()
    private val defaults = object : DefaultTemplateReader {
        override fun emailTemplateFor(emailType: EMailType) = EMailTemplate(emailType, "default email $emailType")
        override fun smsTemplateFor(smsType: SmsType) = SmsTemplate(smsType, "default SMS $smsType")
    }

    @Test
    fun `the Default Template of every type is saved, whatever the tenant already has`() {
        every { templateRepository.save(any<EMailTemplate>()) } just runs
        every { templateRepository.save(any<SmsTemplate>()) } just runs

        SetUpDefaultTemplates(defaults, templateRepository).execute()

        EMailType.entries.forEach {
            verify(exactly = 1) { templateRepository.save(EMailTemplate(it, "default email $it")) }
        }
        SmsType.entries.forEach {
            verify(exactly = 1) { templateRepository.save(SmsTemplate(it, "default SMS $it")) }
        }
    }
}
