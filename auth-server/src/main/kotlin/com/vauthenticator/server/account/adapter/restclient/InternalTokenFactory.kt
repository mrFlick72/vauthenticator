package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.keys.domain.KeyNotFoundException
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.Kid
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.*

private const val IDENTITY_SERVER_AUDIENCE = "vauthenticator-identity-server"
private val LIFETIME = Duration.ofSeconds(60)
private val NOT_REUSED_BEFORE_EXPIRY = Duration.ofSeconds(10)

/**
 * This server's own token for the identity server's internal API (root ADR 0006), signed with its signature keys. It
 * names no account holder and no client app: no `sub`, no `user_name`. Never log it.
 */
class InternalTokenFactory(
    private val keyRepository: KeyRepository,
    private val jwtEncoder: JwtEncoder,
    private val issuer: String,
    private val clock: Clock
) {

    @Volatile
    private var current: InternalToken? = null

    fun token(): String =
        (reusable() ?: synchronized(this) { reusable() ?: newToken().also { current = it } }).value

    // the keys are read every time: a key can be rotated or deleted by another replica
    private fun reusable(): InternalToken? = current
        ?.takeIf { clock.instant() < it.expiresAt - NOT_REUSED_BEFORE_EXPIRY }
        ?.takeIf { it.kid in currentKids() }

    private fun currentKids(): List<Kid> = keyRepository.signatureKeys().validKeys().keys.map { it.kid }

    private fun newToken(): InternalToken {
        val kid = currentKids().randomOrNull() ?: throw KeyNotFoundException("no signature key for the internal token")
        // a JWT tells the time in seconds
        val issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS)
        val expiresAt = issuedAt + LIFETIME
        val claims = JwtClaimsSet.builder()
            .issuer(issuer)
            .audience(listOf(IDENTITY_SERVER_AUDIENCE))
            .claim("scope", listOf(Scope.INTERNAL_IDENTITY.content))
            .issuedAt(issuedAt)
            .expiresAt(expiresAt)
            .id(UUID.randomUUID().toString())
            .build()
        val header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(kid.content()).build()

        return InternalToken(jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue, kid, expiresAt)
    }

    // not a data class: its toString would show the token
    private class InternalToken(val value: String, val kid: Kid, val expiresAt: Instant)
}
