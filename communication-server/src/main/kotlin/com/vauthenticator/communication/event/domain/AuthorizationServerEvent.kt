package com.vauthenticator.communication.event.domain

import com.vauthenticator.communication.message.domain.EMailMessage
import com.vauthenticator.communication.message.domain.Message
import com.vauthenticator.communication.message.domain.SmsMessage
import com.vauthenticator.communication.message.domain.UndeliverableException
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsType
import java.time.Instant

/**
 * A fact the authorization server published on its events Channel (`auth-server/docs/authorization-server-events.md`).
 * [account] is the account holder's values, [data] the rest of the public fact and [secret] what must be proven (a
 * code, a link carrying a Ticket): it may only be delivered, never stored or logged.
 */
data class AuthorizationServerEvent(
    val id: String,
    val type: String,
    val account: Map<String, Any>,
    val data: Map<String, Any>,
    val secret: Map<String, Any>
)

/**
 * The fixed mapping from the events this server reacts to, to the one email or SMS each calls for. Every template gets
 * the account holder's values, then the secret's; an MFA code goes to the event's MFA Channel by email or SMS, as
 * its MFA Method says, and the channel is the `email` or `phone` its template sees.
 */
object EventMessages {

    /** @return the message the event calls for, or null when this server does not react to it */
    fun messageFor(event: AuthorizationServerEvent): Message? = when (event.type) {
        "AccountSignedUp" -> email(event, EMailType.WELCOME)
        "EmailVerificationChallengeIssued" -> email(event, EMailType.EMAIL_VERIFICATION)
        "ResetPasswordChallengeIssued" -> email(event, EMailType.RESET_PASSWORD)
        "MfaChallengeIssued" -> mfa(event)
        else -> null
    }

    private fun email(event: AuthorizationServerEvent, emailType: EMailType): EMailMessage {
        val placeholders = event.account + event.secret
        requirePlaceholders(emailType.requiredPlaceholders, placeholders)
        return EMailMessage(event.id, emailType, event.requiredAccount("email"), placeholders, event.validUntil())
    }

    private fun mfa(event: AuthorizationServerEvent): Message {
        val mfaChannel = event.requiredData("mfaChannel")
        return when (event.requiredData("mfaMethod")) {
            "EMAIL_MFA_METHOD" -> {
                val placeholders = event.account + mapOf("email" to mfaChannel) + event.secret
                requirePlaceholders(EMailType.MFA.requiredPlaceholders, placeholders)
                EMailMessage(event.id, EMailType.MFA, mfaChannel, placeholders, event.validUntil())
            }

            "SMS_MFA_METHOD" -> {
                val placeholders = event.account + mapOf("phone" to mfaChannel) + event.secret
                requirePlaceholders(SmsType.MFA.requiredPlaceholders, placeholders)
                SmsMessage(event.id, SmsType.MFA, mfaChannel, placeholders, event.validUntil())
            }

            else -> throw InvalidEventException("unknown mfaMethod: expected EMAIL_MFA_METHOD or SMS_MFA_METHOD")
        }
    }

    private fun AuthorizationServerEvent.requiredAccount(field: String) =
        (account[field] as? String)?.takeIf { it.isNotBlank() }
            ?: throw InvalidEventException("data.account.$field is missing")

    private fun AuthorizationServerEvent.requiredData(field: String) =
        (data[field] as? String)?.takeIf { it.isNotBlank() } ?: throw InvalidEventException("data.$field is missing")

    private fun AuthorizationServerEvent.validUntil(): Instant? =
        (data["validUntil"] as? String)?.let {
            try {
                Instant.parse(it)
            } catch (e: RuntimeException) {
                throw InvalidEventException("data.validUntil is not an ISO-8601 instant", e)
            }
        }

    private fun requirePlaceholders(required: Set<String>, placeholders: Map<String, Any>) {
        val missing = required.filter { placeholders[it].let { value -> value == null || (value is String && value.isBlank()) } }
        if (missing.isNotEmpty()) {
            throw InvalidEventException("missing values: ${missing.sorted()}")
        }
    }
}

/** Reads an event from the payload of a message on the authorization server's events Channel. */
fun interface AuthorizationServerEventReader {
    /** @throws InvalidEventException when the payload is not an event of the contract */
    fun read(payload: String): AuthorizationServerEvent
}

class InvalidEventException(message: String, cause: Throwable? = null) : UndeliverableException(message, cause)
