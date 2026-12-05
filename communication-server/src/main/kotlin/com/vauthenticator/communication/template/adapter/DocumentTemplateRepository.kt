package com.vauthenticator.communication.template.adapter

import com.vauthenticator.communication.template.domain.CommunicationDocumentType
import com.vauthenticator.communication.template.domain.EMailTemplate
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsTemplate
import com.vauthenticator.communication.template.domain.SmsType
import com.vauthenticator.communication.template.domain.TemplateNotSetUpException
import com.vauthenticator.communication.template.domain.TemplateRepository
import com.vauthenticator.platform.document.domain.Document
import com.vauthenticator.platform.document.domain.DocumentNotFoundException
import com.vauthenticator.platform.document.domain.DocumentRepository
import org.springframework.http.MediaType

/** Keeps each template as a Document, as exact text: what an admin saves is what is rendered. */
class DocumentTemplateRepository(private val documentRepository: DocumentRepository) : TemplateRepository {

    override fun emailTemplateFor(emailType: EMailType) =
        EMailTemplate(emailType, load(CommunicationDocumentType.EMAIL, emailType.path, "email $emailType"))

    override fun smsTemplateFor(smsType: SmsType) =
        SmsTemplate(smsType, load(CommunicationDocumentType.SMS, smsType.path, "SMS $smsType"))

    override fun save(template: EMailTemplate) = documentRepository.saveDocument(
        CommunicationDocumentType.EMAIL.content,
        Document(MediaType.TEXT_HTML_VALUE, template.emailType.path, template.body.toByteArray())
    )

    override fun save(template: SmsTemplate) = documentRepository.saveDocument(
        CommunicationDocumentType.SMS.content,
        Document(MediaType.TEXT_PLAIN_VALUE, template.smsType.path, template.body.toByteArray())
    )

    private fun load(documentType: CommunicationDocumentType, path: String, name: String): String =
        try {
            String(documentRepository.loadDocument(documentType.content, path).content)
        } catch (e: DocumentNotFoundException) {
            throw TemplateNotSetUpException("the $name template is not set up", e)
        }
}
