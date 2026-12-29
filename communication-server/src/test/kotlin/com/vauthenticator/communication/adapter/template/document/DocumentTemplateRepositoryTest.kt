package com.vauthenticator.communication.adapter.template.document

import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsTemplate
import com.vauthenticator.communication.domain.template.SmsType
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.platform.document.adapter.FileSystemDocumentRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DocumentTemplateRepositoryTest {

    @TempDir
    lateinit var storage: Path

    private val uut by lazy { DocumentTemplateRepository(FileSystemDocumentRepository(storage.toString())) }

    @Test
    fun `a template is kept where the authorization server kept it, so a tenant's templates copy over as they are`() {
        val emailFiles = mapOf(
            EMailType.WELCOME to "email/templates/welcome.html",
            EMailType.EMAIL_VERIFICATION to "email/templates/email-verify-challenge.html",
            EMailType.RESET_PASSWORD to "email/templates/reset-password.html",
            EMailType.MFA to "email/templates/mfa-challenge.html"
        )
        val smsFiles = mapOf(SmsType.MFA to "sms/templates/mfa-challenge.txt")
        assertThat(emailFiles.keys).containsExactlyInAnyOrderElementsOf(EMailType.entries)
        assertThat(smsFiles.keys).containsExactlyInAnyOrderElementsOf(SmsType.entries)

        emailFiles.forEach { (type, file) ->
            uut.save(EMailTemplate(type, "hi {{ firstName }}, $type"))

            assertThat(storage.resolve(file)).hasContent("hi {{ firstName }}, $type")
            assertThat(uut.emailTemplateFor(type).body).isEqualTo("hi {{ firstName }}, $type")
        }
        smsFiles.forEach { (type, file) ->
            uut.save(SmsTemplate(type, "code {{ mfaCode }}, $type"))

            assertThat(storage.resolve(file)).hasContent("code {{ mfaCode }}, $type")
            assertThat(uut.smsTemplateFor(type).body).isEqualTo("code {{ mfaCode }}, $type")
        }
    }

    @Test
    fun `a template that was never saved is not set up`() {
        assertThatThrownBy { uut.emailTemplateFor(EMailType.WELCOME) }.isInstanceOf(TemplateNotSetUpException::class.java)
        assertThatThrownBy { uut.smsTemplateFor(SmsType.MFA) }.isInstanceOf(TemplateNotSetUpException::class.java)
    }
}
