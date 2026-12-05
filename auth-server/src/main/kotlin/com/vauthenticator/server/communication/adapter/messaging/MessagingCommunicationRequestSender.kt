package com.vauthenticator.server.communication.adapter.messaging

import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.server.communication.domain.CommunicationRequest
import com.vauthenticator.server.communication.domain.CommunicationRequestSender
import tools.jackson.databind.json.JsonMapper

/**
 * Publishes a Communication Request as JSON on the communication server's request Channel, keyed by its id. Fields
 * without a value are left out, as the contract allows.
 */
class MessagingCommunicationRequestSender(
    private val publisher: MessagePublisher,
    private val requestChannel: String
) : CommunicationRequestSender {

    private val jsonMapper = JsonMapper.builder().build()

    override fun send(request: CommunicationRequest) {
        val json = buildMap {
            put("id", request.id)
            put("kind", request.kind.name)
            put("type", request.type)
            put("destination", request.destination)
            request.locale?.let { put("locale", it) }
            put("placeholders", request.placeholders)
            request.validUntil?.let { put("validUntil", it.toString()) }
        }
        publisher.publish(requestChannel, request.id, jsonMapper.writeValueAsString(json))
    }
}
