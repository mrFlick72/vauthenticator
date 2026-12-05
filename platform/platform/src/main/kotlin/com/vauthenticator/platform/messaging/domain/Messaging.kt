package com.vauthenticator.platform.messaging.domain

/**
 * Sends a message to a Channel. It returns once the message is accepted for delivery, and throws
 * [MessagePublishingException] otherwise: a message is never silently lost on the sending side. The channel and the
 * payload's shape belong to the server that consumes the channel; the platform knows neither.
 */
fun interface MessagePublisher {
    fun publish(channel: String, key: String, payload: String)
}

/** One message received from a Channel. Its payload may carry secrets, so it is never printed. */
data class ReceivedMessage(val channel: String, val key: String?, val payload: String) {
    override fun toString() = "ReceivedMessage(channel=$channel, key=$key, payload=*****)"
}

/**
 * Handles the messages of one Channel. Returning means the message is handled. Throwing [PermanentFailure] sets it
 * aside as a Dead Letter at once; throwing anything else retries it for a while before setting it aside.
 */
fun interface MessageHandler {
    fun handle(message: ReceivedMessage)
}

/** A server receives a Channel by declaring one of these as a bean. */
data class MessageSubscription(val channel: String, val handler: MessageHandler)

/** A message the handler can never handle, however often it is retried: it goes straight to the Dead Letter. */
open class PermanentFailure(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class MessagePublishingException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
