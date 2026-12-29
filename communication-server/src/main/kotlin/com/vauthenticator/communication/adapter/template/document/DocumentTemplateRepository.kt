package com.vauthenticator.communication.adapter.template.document

import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsTemplate
import com.vauthenticator.communication.domain.template.SmsType
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.communication.domain.template.TemplateRepository
import com.vauthenticator.platform.document.domain.Document
import com.vauthenticator.platform.document.domain.DocumentNotFoundException
import com.vauthenticator.platform.document.domain.DocumentRepository
import org.springframework.http.MediaType

// the Document Types and paths are the ones the authorization server used before the split, so a tenant's templates
// are copied over as they are: changing one loses the templates already stored
private const val EMAIL_DOCUMENT_TYPE = "email"
private const val SMS_DOCUMENT_TYPE = "sms"

/** Keeps each template as a Document, as exact text: what an admin saves is what is rendered. */
class DocumentTemplateRepository(private val documentRepository: DocumentRepository) : TemplateRepository {

    override fun emailTemplateFor(emailType: EMailType) =
        EMailTemplate(emailType, load(EMAIL_DOCUMENT_TYPE, pathOf(emailType), "email $emailType"))

    override fun smsTemplateFor(smsType: SmsType) =
        SmsTemplate(smsType, load(SMS_DOCUMENT_TYPE, pathOf(smsType), "SMS $smsType"))

    override fun save(template: EMailTemplate) = documentRepository.saveDocument(
        EMAIL_DOCUMENT_TYPE,
        Document(MediaType.TEXT_HTML_VALUE, pathOf(template.emailType), template.body.toByteArray())
    )

    override fun save(template: SmsTemplate) = documentRepository.saveDocument(
        SMS_DOCUMENT_TYPE,
        Document(MediaType.TEXT_PLAIN_VALUE, pathOf(template.smsType), template.body.toByteArray())
    )

    private fun pathOf(emailType: EMailType) = when (emailType) {
        EMailType.WELCOME -> "templates/welcome.html"
        EMailType.EMAIL_VERIFICATION -> "templates/email-verify-challenge.html"
        EMailType.RESET_PASSWORD -> "templates/reset-password.html"
        EMailType.MFA -> "templates/mfa-challenge.html"
    }

    private fun pathOf(smsType: SmsType) = when (smsType) {
        SmsType.MFA -> "templates/mfa-challenge.txt"
    }

    private fun load(documentType: String, path: String, name: String): String =
        try {
            String(documentRepository.loadDocument(documentType, path).content)
        } catch (e: DocumentNotFoundException) {
            throw TemplateNotSetUpException("the $name template is not set up", e)
        }
}
