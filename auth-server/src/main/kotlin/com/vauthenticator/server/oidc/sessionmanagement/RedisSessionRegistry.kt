package com.vauthenticator.server.oidc.sessionmanagement

import com.vauthenticator.platform.extensions.toSha256
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.security.core.session.SessionInformation
import org.springframework.security.core.session.SessionRegistry
import org.springframework.security.core.userdetails.UserDetails
import java.security.Principal
import java.time.Clock
import java.time.Duration
import java.util.*

/**
 * The sessions each account holder authorized client apps from, shared by every replica. Spring Authorization Server
 * puts the session in the ID token (`sid`) when a client app exchanges its code, and checks it at logout: with its own
 * in-memory registry the two fail when they reach a replica other than the one that authorized.
 *
 * Kept per account in a sorted set, by the time of the last authorization, for as long as a session lasts.
 */
class RedisSessionRegistry(
    private val redisTemplate: RedisTemplate<String, String>,
    private val sessionTimeout: Duration,
    private val clock: Clock
) : SessionRegistry {

    override fun registerNewSession(sessionId: String, principal: Any) {
        val key = keyFor(principal)
        val now = clock.instant()
        redisTemplate.opsForZSet().removeRangeByScore(key, 0.0, now.minus(sessionTimeout).toEpochMilli().toDouble())
        redisTemplate.opsForZSet().add(key, sessionId, now.toEpochMilli().toDouble())
        redisTemplate.expire(key, sessionTimeout)
    }

    override fun getAllSessions(principal: Any, includeExpiredSessions: Boolean): List<SessionInformation> =
        redisTemplate.opsForZSet().rangeWithScores(keyFor(principal), 0, -1).orEmpty()
            .map { SessionInformation(principal, it.value!!, Date(it.score!!.toLong())) }

    /** Sessions are looked up by account only; an ended one goes away with time, or at the next registration. */
    override fun getSessionInformation(sessionId: String): SessionInformation? = null

    override fun refreshLastRequest(sessionId: String) = Unit

    override fun removeSessionInformation(sessionId: String) = Unit

    override fun getAllPrincipals(): List<Any> =
        throw UnsupportedOperationException("the accounts with a session are not listed")

    private fun keyFor(principal: Any) =
        "vauthenticator:oidc-sessions:" + nameOf(principal).toSha256()

    private fun nameOf(principal: Any) = when (principal) {
        is UserDetails -> principal.username
        is Principal -> principal.name
        else -> principal.toString()
    }
}
