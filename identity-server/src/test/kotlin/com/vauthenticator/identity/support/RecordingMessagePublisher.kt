package com.vauthenticator.identity.support

import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.platform.messaging.domain.MessagePublishingException
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.CopyOnWriteArrayList

/** Stands in for the broker: import it in a test of the whole server that publishes, so none needs one. */
class RecordingMessagePublisher : MessagePublisher {
    val published = CopyOnWriteArrayList<String>()

    /** The Channel of each publish, in the order of [published]. */
    val channels = CopyOnWriteArrayList<String>()

    /** The event type the broker refuses, none by default. */
    var refused: String? = null

    override fun publish(channel: String, key: String, payload: String) {
        if (typeOf(payload) == refused) throw MessagePublishingException("refused by the test")
        published += payload
        channels += channel
    }

    fun publishedTypes() = published.map(::typeOf)

    fun clear() {
        published.clear()
        channels.clear()
        refused = null
    }

    private fun typeOf(payload: String) = JsonMapper.shared().readTree(payload).get("type").asString()
}
