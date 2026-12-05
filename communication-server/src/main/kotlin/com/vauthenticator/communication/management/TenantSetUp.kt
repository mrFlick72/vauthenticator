package com.vauthenticator.communication.management

import com.vauthenticator.communication.template.domain.EMailTemplate
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsTemplate
import com.vauthenticator.communication.template.domain.SmsType
import com.vauthenticator.communication.template.domain.TemplateRepository
import org.springframework.boot.actuate.endpoint.annotation.Endpoint
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation
import org.springframework.core.io.ClassPathResource
import org.springframework.http.ResponseEntity

/**
 * Saves the Default Template of every Email Type and SMS Type, shipped in the jar under `communication/default`.
 * It replaces any template already there: tenant setup is meant for a new tenant only.
 */
class DefaultTemplateSetUpJob(private val templateRepository: TemplateRepository) {

    fun execute() {
        EMailType.entries.forEach { templateRepository.save(EMailTemplate(it, defaultTemplate("email", it.path))) }
        SmsType.entries.forEach { templateRepository.save(SmsTemplate(it, defaultTemplate("sms", it.path))) }
    }

    private fun defaultTemplate(folder: String, path: String) =
        String(ClassPathResource("communication/default/$folder/${path.substringAfterLast("/")}").contentAsByteArray)
}

/**
 * This server's part of the Tenant Setup. Run it before the authorization server's: that setup creates the first
 * accounts, whose welcome emails need the templates in place.
 */
@Endpoint(id = "tenant-setup")
class TenantSetUpEndPoint(private val defaultTemplateSetUpJob: DefaultTemplateSetUpJob) {

    @WriteOperation
    fun tenantInit(): ResponseEntity<Unit> {
        defaultTemplateSetUpJob.execute()
        return ResponseEntity.noContent().build()
    }
}
