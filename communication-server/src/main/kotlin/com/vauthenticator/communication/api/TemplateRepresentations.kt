package com.vauthenticator.communication.api

import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsTemplate
import com.vauthenticator.communication.domain.template.SmsType

data class EMailTemplateRepresentation(val emailType: EMailType, val body: String) {
    fun toDomain() = EMailTemplate(emailType, body)
}

data class SmsTemplateRepresentation(val smsType: SmsType, val body: String) {
    fun toDomain() = SmsTemplate(smsType, body)
}

fun EMailTemplate.toRepresentation() = EMailTemplateRepresentation(emailType, body)

fun SmsTemplate.toRepresentation() = SmsTemplateRepresentation(smsType, body)
