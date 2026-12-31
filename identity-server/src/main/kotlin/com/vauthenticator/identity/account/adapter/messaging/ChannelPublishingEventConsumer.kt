package com.vauthenticator.identity.account.adapter.messaging

import com.vauthenticator.identity.account.domain.AccountProfile
import com.vauthenticator.identity.account.domain.emailverification.EmailVerificationChallenge
import com.vauthenticator.identity.account.domain.emailverification.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.identity.account.domain.signup.SignedUpAccount
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordChallengeIssuedEvent
import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import tools.jackson.databind.json.JsonMapper

/**
 * Publishes the events on the list below on this server's events Channel, as the JSON of its contract
 * (`docs/identity-server-events.md`), keyed by a new id per event. An event joins the list deliberately, with its
 * payload designed: once published it is a promise to every subscriber. What must be proven travels in the `secret`
 * part only. It runs for every event, unlike the consumers switched on by `event.consumer.enable.*`: without it no
 * subscriber ever hears of a verification or reset link. A publish the broker does not confirm fails the use case: the
 * caller learns that, though the event may still arrive. A challenge can be asked for again; a sign-up is stored already.
 */
class ChannelPublishingEventConsumer(
    private val publisher: MessagePublisher,
    private val channel: String,
    private val idGenerator: () -> String
) : EventConsumer<VAuthenticatorEvent> {

    private val jsonMapper = JsonMapper.builder().build()

    override fun handleable(event: VAuthenticatorEvent) = publishedTypeOf(event) != null

    override fun accept(event: VAuthenticatorEvent) {
        val id = idGenerator()
        val (data, secret) = partsOf(event.payload)
        val json = buildMap {
            put("id", id)
            put("type", publishedTypeOf(event))
            put("occurredAt", event.timeStamp.toString())
            put("principal", event.principal)
            event.clientId.takeIf { it.isNotEmpty() }?.let { put("clientId", it) }
            put("data", data)
            secret?.let { put("secret", it) }
        }
        publisher.publish(channel, id, jsonMapper.writeValueAsString(json))
    }

    private fun publishedTypeOf(event: VAuthenticatorEvent) = when (event) {
        is SignUpEvent -> "AccountSignedUp"
        is EmailVerificationChallengeIssuedEvent -> "EmailVerificationChallengeIssued"
        is ResetPasswordChallengeIssuedEvent -> "ResetPasswordChallengeIssued"
        else -> null
    }

    private fun partsOf(payload: Any): Pair<Map<String, Any>, Map<String, Any>?> = when (payload) {
        is SignedUpAccount -> mapOf("account" to payload.account.toJson()) to null

        is EmailVerificationChallenge ->
            mapOf("account" to payload.account.toJson(), "validUntil" to payload.validUntil.toString()) to
                    mapOf("verificationEMailLink" to payload.verificationEMailLink)

        is ResetPasswordChallenge ->
            mapOf("account" to payload.account.toJson(), "validUntil" to payload.validUntil.toString()) to
                    mapOf("resetPasswordLink" to payload.resetPasswordLink)

        else -> throw IllegalStateException("no published form for ${payload::class.simpleName}")
    }

    private fun AccountProfile.toJson() = buildMap {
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
