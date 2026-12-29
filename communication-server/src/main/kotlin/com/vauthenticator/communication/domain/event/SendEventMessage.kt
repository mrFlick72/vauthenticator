package com.vauthenticator.communication.domain.event

import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.message.SmsMessage
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.platform.extensions.escapedForLog
import org.slf4j.LoggerFactory
import java.time.Clock

/**
 * Sends the email or SMS an event of the authorization server calls for ([EventMessages]); an event this server does
 * not know is let go. A message past its deadline is dropped, never delivered: a late code or a dead link must not
 * reach the account holder. Logs name the event by id and the message by type only: destinations and values may be
 * secrets.
 */
class SendEventMessage(
    private val sendEMail: SendEMail,
    private val sendSms: SendSms,
    private val clock: Clock
) {

    private val logger = LoggerFactory.getLogger(SendEventMessage::class.java)

    /**
     * @throws com.vauthenticator.communication.domain.message.UndeliverableException when the message can never be
     * delivered; any other failure may succeed on a retry
     */
    fun execute(event: AuthorizationServerEvent) {
        val message = EventMessages.messageFor(event) ?: return
        val reference = "${event.id.escapedForLog()} (${message.typeName()})"

        if (message.isExpiredAt(clock.instant())) {
            logger.warn("message for event $reference expired before it could be delivered: dropped")
            return
        }

        when (message) {
            is EMailMessage -> sendEMail.execute(message)
            is SmsMessage -> sendSms.execute(message)
        }
        logger.info("message for event $reference delivered")
    }
}
