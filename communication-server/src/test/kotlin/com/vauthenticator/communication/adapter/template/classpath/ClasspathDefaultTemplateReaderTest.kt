package com.vauthenticator.communication.adapter.template.classpath

import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.core.io.ClassPathResource

class ClasspathDefaultTemplateReaderTest {

    private val uut = ClasspathDefaultTemplateReader()

    @Test
    fun `every Default Template is read exactly as shipped`() {
        val emails = EMailType.entries.associateWith { uut.emailTemplateFor(it).body }
        val sms = SmsType.entries.associateWith { uut.smsTemplateFor(it).body }

        assertThat(emails).isEqualTo(
            mapOf(
                EMailType.WELCOME to shipped("email/welcome.html"),
                EMailType.EMAIL_VERIFICATION to shipped("email/email-verify-challenge.html"),
                EMailType.RESET_PASSWORD to shipped("email/reset-password.html"),
                EMailType.MFA to shipped("email/mfa-challenge.html")
            )
        )
        assertThat(sms).isEqualTo(mapOf(SmsType.MFA to shipped("sms/mfa-challenge.txt")))
    }

    @Test
    fun `every Default Template uses the placeholders its type requires`() {
        EMailType.entries.forEach { type ->
            assertThat(type.requiredPlaceholders).allSatisfy { assertThat(uut.emailTemplateFor(type).body).contains(it) }
        }
        SmsType.entries.forEach { type ->
            assertThat(type.requiredPlaceholders).allSatisfy { assertThat(uut.smsTemplateFor(type).body).contains(it) }
        }
    }

    private fun shipped(file: String) = String(ClassPathResource("communication/default/$file").contentAsByteArray)
}
