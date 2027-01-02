package com.vauthenticator.server.events.adapter.messaging

import com.vauthenticator.platform.events.EventConsumer
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.platform.messaging.domain.MessagePublisher
import com.vauthenticator.server.account.domain.AccountProfile
import com.vauthenticator.server.account.domain.emailverification.EmailVerificationChallenge
import com.vauthenticator.server.account.domain.emailverification.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.server.account.domain.signup.SignUpEvent
import com.vauthenticator.server.account.domain.signup.SignedUpAccount
import com.vauthenticator.server.mfa.domain.IssuedMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaChallengeIssuedEvent
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordChallenge
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordChallengeIssuedEvent
import tools.jackson.databind.json.JsonMapper

/**
 * Publishes the events on the list below on this server's events Channel, as the JSON of its contract
 * (`docs/authorization-server-events.md`), keyed by a new id per event. An event joins the list deliberately, with
 * its payload designed: once published it is a promise to every subscriber. What must be proven travels in the
 * `secret` part only; the password of a sign-up is never published. It runs for every event, unlike the consumers
 * switched on by `event.consumer.enable.*`: without it no email or SMS is ever sent. A publish the broker refuses
 * fails the use case, so the account holder can ask again.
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
        is MfaChallengeIssuedEvent -> "MfaChallengeIssued"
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

        is IssuedMfaChallenge -> mapOf(
            "account" to payload.account.toJson(),
            "mfaMethod" to payload.mfaMethod.name,
            "mfaChannel" to payload.mfaChannel,
            "validUntil" to payload.validUntil.toString()
        ) to mapOf("mfaCode" to payload.mfaCode)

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
