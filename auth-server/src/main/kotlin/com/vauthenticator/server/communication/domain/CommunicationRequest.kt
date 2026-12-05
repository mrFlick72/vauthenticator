package com.vauthenticator.server.communication.domain

import com.vauthenticator.server.account.domain.Account
import java.time.Clock
import java.time.Duration
import java.time.Instant

enum class CommunicationKind { EMAIL, SMS }

/**
 * The authorization server asking the communication server for one email or SMS. The contract belongs to the
 * communication server (`communication-server/docs/communication-requests.md`); this is the authorization server's
 * side of it. Past [validUntil] it is never delivered.
 */
data class CommunicationRequest(
    val id: String,
    val kind: CommunicationKind,
    val type: String,
    val destination: String,
    val locale: String?,
    val placeholders: Map<String, Any>,
    val validUntil: Instant?
)

/** Hands a Communication Request over to the communication server; it is delivered later, or never. */
fun interface CommunicationRequestSender {
    /** @throws com.vauthenticator.platform.messaging.domain.MessagePublishingException when it could not be handed over */
    fun send(request: CommunicationRequest)
}

/**
 * Asks for an email of one [EMailType]. The placeholders are every account value the templates had before the split
 * (`messageContextFrom`) with the use case's values on top, and the destination is the `email` among them: the
 * account's address, or the MFA channel. A request for something with a lifetime is valid for [validity].
 */
class CommunicationRequestEMailSender(
    private val emailType: EMailType,
    private val sender: CommunicationRequestSender,
    private val clock: Clock,
    private val idGenerator: () -> String,
    private val validity: Duration? = null
) : EMailSenderService {

    override fun sendFor(account: Account, emailContext: MessageContext) {
        val placeholders = messageContextFrom(account) + emailContext
        sender.send(
            CommunicationRequest(
                id = idGenerator(),
                kind = CommunicationKind.EMAIL,
                type = emailType.name,
                destination = placeholders["email"] as String,
                locale = account.locale?.formattedLocale(),
                placeholders = placeholders,
                validUntil = validity?.let { clock.instant().plus(it) }
            )
        )
    }
}

/** Asks for an SMS of one [SmsType], to the `phone` among its placeholders, as [CommunicationRequestEMailSender] does. */
class CommunicationRequestSmsSender(
    private val smsType: SmsType,
    private val sender: CommunicationRequestSender,
    private val clock: Clock,
    private val idGenerator: () -> String,
    private val validity: Duration? = null
) : SmsSenderService {

    override fun sendFor(account: Account, smsContext: MessageContext) {
        val placeholders = messageContextFrom(account) + smsContext
        sender.send(
            CommunicationRequest(
                id = idGenerator(),
                kind = CommunicationKind.SMS,
                type = smsType.name,
                destination = placeholders["phone"] as String,
                locale = account.locale?.formattedLocale(),
                placeholders = placeholders,
                validUntil = validity?.let { clock.instant().plus(it) }
            )
        )
    }
}
