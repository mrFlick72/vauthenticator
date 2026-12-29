package com.vauthenticator.communication.domain.event

import com.vauthenticator.communication.domain.email.SendEMail
import com.vauthenticator.communication.domain.message.EMailMessage
import com.vauthenticator.communication.domain.message.SmsMessage
import com.vauthenticator.communication.domain.message.UndeliverableException
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.platform.extensions.escapedForLog
import com.vauthenticator.platform.messaging.domain.MessageHandler
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
import org.slf4j.LoggerFactory
import java.time.Clock

/**
 * Receives the authorization server's events and sends the email or SMS each one it knows calls for
 * ([EventMessages]); any other event is not for this server and is let go. A message past its deadline is dropped,
 * never delivered: a late code or a dead link must not reach the account holder. An event whose message can never be
 * delivered is a Permanent Failure. Logs name the event by id and the message by type only: destinations and values
 * may be secrets.
 */
class AuthorizationServerEventHandler(
    private val reader: AuthorizationServerEventReader,
    private val sendEMail: SendEMail,
    private val sendSms: SendSms,
    private val clock: Clock
) : MessageHandler {

    private val logger = LoggerFactory.getLogger(AuthorizationServerEventHandler::class.java)

    override fun handle(message: ReceivedMessage) {
        val reference = message.key.orEmpty().escapedForLog()
        val toSend = try {
            EventMessages.messageFor(reader.read(message.payload)) ?: return
        } catch (e: InvalidEventException) {
            throw PermanentFailure("invalid event $reference: ${e.message}", e)
        }
        val messageReference = "$reference (${toSend.typeName()})"

        if (toSend.isExpiredAt(clock.instant())) {
            logger.warn("message for event $messageReference expired before it could be delivered: dropped")
            return
        }

        try {
            when (toSend) {
                is EMailMessage -> sendEMail.send(toSend)
                is SmsMessage -> sendSms.send(toSend)
            }
            logger.info("message for event $messageReference delivered")
        } catch (e: TemplateNotSetUpException) {
            throw PermanentFailure("message for event $messageReference: ${e.message}", e)
        } catch (e: UndeliverableException) {
            throw PermanentFailure("message for event $messageReference: ${e.message}", e)
        }
    }
}
