package com.vauthenticator.communication.message.domain

import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsType
import java.time.Instant

/**
 * One email or SMS this server sends: to one destination, rendered from the template of its type with its
 * placeholders. [id] names it in logs, never its destination or placeholder values, which may be secrets. Past
 * [validUntil], when set, it is never delivered.
 */
sealed interface Message {
    val id: String
    val destination: String
    val placeholders: Map<String, Any>
    val validUntil: Instant?

    fun typeName(): String

    fun isExpiredAt(now: Instant) = validUntil?.let { now.isAfter(it) } ?: false
}

data class EMailMessage(
    override val id: String,
    val emailType: EMailType,
    override val destination: String,
    override val placeholders: Map<String, Any>,
    override val validUntil: Instant? = null
) : Message {
    override fun typeName() = "EMAIL/$emailType"
}

data class SmsMessage(
    override val id: String,
    val smsType: SmsType,
    override val destination: String,
    override val placeholders: Map<String, Any>,
    override val validUntil: Instant? = null
) : Message {
    override fun typeName() = "SMS/$smsType"
}

/**
 * Something that can never be delivered, however often it is retried. Its message names what is wrong, never a
 * destination or a placeholder value.
 */
open class UndeliverableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class InvalidDestinationException(message: String, cause: Throwable? = null) : UndeliverableException(message, cause)
