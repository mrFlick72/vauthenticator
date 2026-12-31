package com.vauthenticator.communication.adapter.event.messaging

import com.vauthenticator.communication.domain.event.PublishedEvent
import com.vauthenticator.communication.domain.event.InvalidEventException
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import tools.jackson.module.kotlin.readValue

/**
 * Reads the JSON of an events Channel, the same on the authorization server's and the identity server's. Unknown
 * fields are ignored, so a server can add to an event without breaking this server; a JSON null is no value at all.
 */
class JsonPublishedEventReader {

    private val jsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .build()

    /** @throws InvalidEventException when the payload is not an event of the contract */
    fun read(payload: String): PublishedEvent {
        val json = try {
            jsonMapper.readValue<PublishedEventJson>(payload)
        } catch (e: JacksonException) {
            throw InvalidEventException("the payload is not an event", e)
        }
        val data = json.data.orEmpty().withValues()
        @Suppress("UNCHECKED_CAST")
        val account = (json.data?.get("account") as? Map<String, Any?>).orEmpty().withValues()

        return PublishedEvent(
            id = json.id.required("id"),
            type = json.type.required("type"),
            account = account,
            data = data - "account",
            secret = json.secret.orEmpty().withValues()
        )
    }

    private fun String?.required(field: String) =
        this?.takeIf { it.isNotBlank() } ?: throw InvalidEventException("$field is missing")

    private fun Map<String, Any?>.withValues(): Map<String, Any> = filterValues { it != null }.mapValues { it.value!! }
}

private data class PublishedEventJson(
    val id: String? = null,
    val type: String? = null,
    val data: Map<String, Any?>? = null,
    val secret: Map<String, Any?>? = null
)
