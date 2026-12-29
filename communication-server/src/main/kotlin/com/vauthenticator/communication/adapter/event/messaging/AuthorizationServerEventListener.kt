package com.vauthenticator.communication.adapter.event.messaging

import com.vauthenticator.communication.domain.event.SendEventMessage
import com.vauthenticator.communication.domain.message.UndeliverableException
import com.vauthenticator.platform.extensions.escapedForLog
import com.vauthenticator.platform.messaging.domain.MessageHandler
import com.vauthenticator.platform.messaging.domain.PermanentFailure
import com.vauthenticator.platform.messaging.domain.ReceivedMessage

/**
 * Receives the authorization server's events and has their message sent ([SendEventMessage]). An event whose message
 * can never be delivered is a Permanent Failure; any other failure is left as it is, to be retried. A failure names
 * the event by its id, the message key, and its type only: the payload may carry secrets.
 */
class AuthorizationServerEventListener(
    private val reader: JsonAuthorizationServerEventReader,
    private val sendEventMessage: SendEventMessage
) : MessageHandler {

    override fun handle(message: ReceivedMessage) {
        val reference = "event ${message.key.orEmpty().escapedForLog()}"
        val event = undeliverableIsPermanent(reference) { reader.read(message.payload) }
        undeliverableIsPermanent("$reference (${event.type.escapedForLog()})") { sendEventMessage.execute(event) }
    }

    private fun <T> undeliverableIsPermanent(reference: String, action: () -> T): T =
        try {
            action()
        } catch (e: UndeliverableException) {
            throw PermanentFailure("$reference is undeliverable: ${e.message}", e)
        }
}
