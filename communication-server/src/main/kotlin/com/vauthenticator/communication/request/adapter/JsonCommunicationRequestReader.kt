package com.vauthenticator.communication.request.adapter

import com.vauthenticator.communication.request.domain.CommunicationRequest
import com.vauthenticator.communication.request.domain.CommunicationRequestReader
import com.vauthenticator.communication.request.domain.EMailRequest
import com.vauthenticator.communication.request.domain.InvalidCommunicationRequestException
import com.vauthenticator.communication.request.domain.SmsRequest
import com.vauthenticator.communication.template.domain.EMailType
import com.vauthenticator.communication.template.domain.SmsType
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import tools.jackson.module.kotlin.readValue
import java.time.Instant

/**
 * Reads the JSON contract of the request Channel (`docs/communication-requests.md`). Unknown fields are ignored, so
 * a producer can send a newer contract's fields without breaking this server.
 */
class JsonCommunicationRequestReader : CommunicationRequestReader {

    private val jsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .build()

    override fun read(payload: String): CommunicationRequest {
        val json = try {
            jsonMapper.readValue<CommunicationRequestJson>(payload)
        } catch (e: JacksonException) {
            throw InvalidCommunicationRequestException("the payload is not a communication request", e)
        }

        val id = json.id.required("id")
        val destination = json.destination.required("destination")
        // a JSON null is no value at all
        val placeholders = json.placeholders.orEmpty().filterValues { it != null }.mapValues { it.value!! }

        return when (json.kind.required("kind")) {
            "EMAIL" -> {
                val emailType = enumValue<EMailType>(json.type.required("type"))
                requirePlaceholders(emailType.requiredPlaceholders, placeholders)
                EMailRequest(id, emailType, destination, json.locale, placeholders, json.validUntil)
            }

            "SMS" -> {
                val smsType = enumValue<SmsType>(json.type.required("type"))
                requirePlaceholders(smsType.requiredPlaceholders, placeholders)
                SmsRequest(id, smsType, destination, json.locale, placeholders, json.validUntil)
            }

            else -> throw InvalidCommunicationRequestException("unknown kind: expected EMAIL or SMS")
        }
    }

    private fun String?.required(field: String) =
        this?.takeIf { it.isNotBlank() } ?: throw InvalidCommunicationRequestException("$field is missing")

    private inline fun <reified E : Enum<E>> enumValue(name: String): E =
        enumValues<E>().firstOrNull { it.name == name }
            ?: throw InvalidCommunicationRequestException("unknown type for ${E::class.simpleName}")

    private fun requirePlaceholders(required: Set<String>, placeholders: Map<String, Any>) {
        val missing = required.filter { placeholders[it].let { value -> value == null || (value is String && value.isBlank()) } }
        if (missing.isNotEmpty()) {
            throw InvalidCommunicationRequestException("missing placeholders: ${missing.sorted()}")
        }
    }
}

private data class CommunicationRequestJson(
    val id: String? = null,
    val kind: String? = null,
    val type: String? = null,
    val destination: String? = null,
    val locale: String? = null,
    val placeholders: Map<String, Any?>? = null,
    val validUntil: Instant? = null
)
