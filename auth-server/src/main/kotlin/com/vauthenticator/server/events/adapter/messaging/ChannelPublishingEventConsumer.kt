package com.vauthenticator.server.events.adapter.messaging

import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.events.MfaChallengeIssuedEvent
import com.vauthenticator.server.mfa.domain.IssuedMfaChallenge
import tools.jackson.databind.json.JsonMapper

/**
 * Publishes `MfaChallengeIssued` on this server's events Channel, as the JSON of its contract
 * (`docs/authorization-server-events.md`), keyed by a new id per event. Another event joins it deliberately, with its
 * payload designed: once published it is a promise to every subscriber. What must be proven travels in the `secret`
 * part only. It runs for every event, unlike the consumers switched on by `event.consumer.enable.*`: without it no MFA
 * code is ever sent. A publish the broker refuses fails the use case, so the account holder can ask again.
 */
class ChannelPublishingEventConsumer(
    private val publisher: MessagePublisher,
    private val channel: String,
    private val idGenerator: () -> String
) : EventConsumer<VAuthenticatorEvent> {

    private val jsonMapper = JsonMapper.builder().build()

    override fun handleable(event: VAuthenticatorEvent) = event is MfaChallengeIssuedEvent

    override fun accept(event: VAuthenticatorEvent) {
        val id = idGenerator()
        val challenge = event.payload as IssuedMfaChallenge
        val json = buildMap {
            put("id", id)
            put("type", "MfaChallengeIssued")
            put("occurredAt", event.timeStamp.toString())
            put("principal", event.principal)
            event.clientId.takeIf { it.isNotEmpty() }?.let { put("clientId", it) }
            put(
                "data", mapOf(
                    "account" to challenge.account.toJson(),
                    "mfaMethod" to challenge.mfaMethod.name,
                    "mfaChannel" to challenge.mfaChannel,
                    "validUntil" to challenge.validUntil.toString()
                )
            )
            put("secret", mapOf("mfaCode" to challenge.mfaCode))
        }
        publisher.publish(channel, id, jsonMapper.writeValueAsString(json))
    }

    private fun AccountHolder.toJson() = buildMap {
        put("username", username)
        put("email", email)
        put("firstName", firstName)
        put("lastName", lastName)
        birthDate?.let { put("birthDate", it) }
        phone?.let { put("phone", it) }
        locale?.let { put("locale", it) }
        put("enabled", enabled)
        put("authorities", authorities.sorted())
    }
}
