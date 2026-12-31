package com.vauthenticator.identity.support

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.util.Date
import java.util.UUID

/** Publishes its keys and signs tokens with them, for the tests that need the server to verify a real one. */
class AuthorizationServerStub {

    private val key = RSAKeyGenerator(2048).keyID("key").generate()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/jwks") { exchange ->
            val body = JWKSet(key.toPublicJWK()).toString().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }

    val jwkSetUri = "http://127.0.0.1:${server.address.port}/jwks"

    fun token(claims: Map<String, Any>, expiresAt: Instant = Instant.now().plusSeconds(60)): String =
        signed(
            JWTClaimsSet.Builder()
                .subject("a-client-app")
                .expirationTime(Date.from(expiresAt))
                .apply { claims.forEach { (name, value) -> claim(name, value) } }
                .build()
        )

    /** What the authorization server calls the internal API with: these claims and no other. */
    fun internalToken(): String {
        val now = Instant.now()
        return signed(
            JWTClaimsSet.Builder()
                .issuer("https://auth.example.com")
                .audience(listOf("vauthenticator-identity-server"))
                .claim("scope", listOf("internal:identity"))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(60)))
                .jwtID(UUID.randomUUID().toString())
                .build()
        )
    }

    private fun signed(claims: JWTClaimsSet) =
        SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(), claims)
            .apply { sign(RSASSASigner(key)) }
            .serialize()

    fun stop() = server.stop(0)
}
