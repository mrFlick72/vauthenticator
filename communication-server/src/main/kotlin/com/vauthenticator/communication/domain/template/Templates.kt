package com.vauthenticator.communication.domain.template

import com.vauthenticator.communication.domain.message.UndeliverableException

/**
 * The purpose an email is sent for; each has exactly one Email Template. [requiredPlaceholders] are the
 * values an event that calls for this type must provide: without them the email is useless.
 */
enum class EMailType(val requiredPlaceholders: Set<String> = emptySet()) {
    WELCOME,
    EMAIL_VERIFICATION(setOf("verificationEMailLink")),
    RESET_PASSWORD(setOf("resetPasswordLink")),
    MFA(setOf("mfaCode"));
}

/** The purpose an SMS is sent for; each has exactly one SMS Template. */
enum class SmsType(val requiredPlaceholders: Set<String> = emptySet()) {
    MFA(setOf("mfaCode"));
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
