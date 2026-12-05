package com.vauthenticator.communication.request.domain

import com.vauthenticator.communication.email.domain.SendEMail
import com.vauthenticator.communication.sms.domain.SendSms
import com.vauthenticator.communication.template.domain.TemplateNotSetUpException
import com.vauthenticator.platform.extensions.escapedForLog
import com.vauthenticator.platform.messaging.domain.MessageHandler
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage
import org.slf4j.LoggerFactory
import java.time.Clock

/**
 * Receives the Communication Requests of the request Channel. A request past its deadline is dropped, never
 * delivered: a late code or a dead link must not reach the account holder. A request that can never be delivered
 * is a Permanent Failure. Logs name the request by id and type only: destinations and placeholder values may be
 * secrets.
 */
class CommunicationRequestHandler(
    private val reader: CommunicationRequestReader,
    private val sendEMail: SendEMail,
    private val sendSms: SendSms,
    private val clock: Clock
) : MessageHandler {

    private val logger = LoggerFactory.getLogger(CommunicationRequestHandler::class.java)

    override fun handle(message: ReceivedMessage) {
        val request = try {
            reader.read(message.payload)
        } catch (e: InvalidCommunicationRequestException) {
            throw PermanentFailure("invalid communication request ${message.key.orEmpty().escapedForLog()}: ${e.message}", e)
        }
        val reference = "${request.id.escapedForLog()} (${request.typeName()})"

        if (request.isExpiredAt(clock.instant())) {
            logger.warn("communication request $reference expired before it could be delivered: dropped")
            return
        }

        try {
            when (request) {
                is EMailRequest -> sendEMail.send(request)
                is SmsRequest -> sendSms.send(request)
            }
            logger.info("communication request $reference delivered")
        } catch (e: TemplateNotSetUpException) {
            throw PermanentFailure("communication request $reference: ${e.message}", e)
        } catch (e: UndeliverableCommunicationRequestException) {
            throw PermanentFailure("communication request $reference: ${e.message}", e)
        }
    }
}
