package com.vauthenticator.communication.adapter.template.classpath

import com.vauthenticator.communication.domain.template.DefaultTemplateReader
import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsTemplate
import com.vauthenticator.communication.domain.template.SmsType
import org.springframework.core.io.ClassPathResource

/** Reads the Default Templates from the jar, under `communication/default`, as exact text. */
class ClasspathDefaultTemplateReader : DefaultTemplateReader {

    override fun emailTemplateFor(emailType: EMailType) = EMailTemplate(emailType, load("email/${fileOf(emailType)}"))

    override fun smsTemplateFor(smsType: SmsType) = SmsTemplate(smsType, load("sms/${fileOf(smsType)}"))

    private fun fileOf(emailType: EMailType) = when (emailType) {
        EMailType.WELCOME -> "welcome.html"
        EMailType.EMAIL_VERIFICATION -> "email-verify-challenge.html"
        EMailType.RESET_PASSWORD -> "reset-password.html"
        EMailType.MFA -> "mfa-challenge.html"
    }

    private fun fileOf(smsType: SmsType) = when (smsType) {
        SmsType.MFA -> "mfa-challenge.txt"
    }

    private fun load(file: String) = String(ClassPathResource("communication/default/$file").contentAsByteArray)
}
