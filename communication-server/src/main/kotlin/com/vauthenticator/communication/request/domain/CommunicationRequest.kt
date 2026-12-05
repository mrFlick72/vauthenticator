package com.vauthenticator.communication.request.domain

import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsType
import java.time.Instant

/**
 * Another server asking for one email or SMS to be sent to one destination. It carries everything needed to render
 * and deliver it, so this server needs no account data. Past [validUntil], when set, it is never delivered. [locale]
 * is reserved: templates have no locale yet.
 */
sealed interface CommunicationRequest {
    val id: String
    val destination: String
    val locale: String?
    val placeholders: Map<String, String>
    val validUntil: Instant?

    fun typeName(): String

    fun isExpiredAt(now: Instant) = validUntil?.let { now.isAfter(it) } ?: false
}

data class EMailRequest(
    override val id: String,
    val emailType: EMailType,
    override val destination: String,
    override val locale: String?,
    override val placeholders: Map<String, String>,
    override val validUntil: Instant?
) : CommunicationRequest {
    override fun typeName() = "EMAIL/$emailType"
}

data class SmsRequest(
    override val id: String,
    val smsType: SmsType,
    override val destination: String,
    override val locale: String?,
    override val placeholders: Map<String, String>,
    override val validUntil: Instant?
) : CommunicationRequest {
    override fun typeName() = "SMS/$smsType"
}

/** Reads a Communication Request from the payload of a message on the request Channel. */
fun interface CommunicationRequestReader {
    /** @throws InvalidCommunicationRequestException when the payload is not a valid Communication Request */
    fun read(payload: String): CommunicationRequest
}

/**
 * A Communication Request that can never be delivered, however often it is retried. Its message names what is wrong,
 * never a destination or a placeholder value.
 */
open class UndeliverableCommunicationRequestException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

class InvalidCommunicationRequestException(message: String, cause: Throwable? = null) :
    UndeliverableCommunicationRequestException(message, cause)

class InvalidDestinationException(message: String, cause: Throwable? = null) :
    UndeliverableCommunicationRequestException(message, cause)
