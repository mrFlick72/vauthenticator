package com.vauthenticator.communication.domain.template

import com.vauthenticator.communication.domain.message.UndeliverableException

/**
 * The purpose an email is sent for; each has exactly one Email Template, stored at [path]. [requiredPlaceholders] are
 * the values an event that calls for this type must provide: without them the email is useless.
 */
enum class EMailType(val path: String, val requiredPlaceholders: Set<String> = emptySet()) {
    WELCOME("templates/welcome.html"),
    EMAIL_VERIFICATION("templates/email-verify-challenge.html", setOf("verificationEMailLink")),
    RESET_PASSWORD("templates/reset-password.html", setOf("resetPasswordLink")),
    MFA("templates/mfa-challenge.html", setOf("mfaCode"));
}

/** The purpose an SMS is sent for; each has exactly one SMS Template, stored at [path]. */
enum class SmsType(val path: String, val requiredPlaceholders: Set<String> = emptySet()) {
    MFA("templates/mfa-challenge.txt", setOf("mfaCode"));
}

/**
 * The Document Types of the Email Templates and SMS Templates. The names are the storage folders the authorization
 * server used before the split, so a tenant's templates are copied over as they are.
 */
enum class CommunicationDocumentType(val content: String) {
    EMAIL("email"), SMS("sms")
}

data class EMailTemplate(val emailType: EMailType, val body: String)

data class SmsTemplate(val smsType: SmsType, val body: String)

interface TemplateRepository {
    /** @throws TemplateNotSetUpException when the tenant has no template for this type */
    fun emailTemplateFor(emailType: EMailType): EMailTemplate

    /** @throws TemplateNotSetUpException when the tenant has no template for this type */
    fun smsTemplateFor(smsType: SmsType): SmsTemplate

    fun save(template: EMailTemplate)

    fun save(template: SmsTemplate)
}

fun interface TemplateRenderer {
    fun render(template: String, placeholders: Map<String, Any>): String
}

class TemplateNotSetUpException(message: String, cause: Throwable? = null) : UndeliverableException(message, cause)
