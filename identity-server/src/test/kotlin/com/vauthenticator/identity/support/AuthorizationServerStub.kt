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

    fun token(claims: Map<String, Any>, expiresAt: Instant = Instant.now().plusSeconds(60)): String {
        val claimsSet = JWTClaimsSet.Builder()
            .subject("a-client-app")
            .expirationTime(Date.from(expiresAt))
            .apply { claims.forEach { (name, value) -> claim(name, value) } }
            .build()
        return SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(), claimsSet)
            .apply { sign(RSASSASigner(key)) }
            .serialize()
    }

    /** What the authorization server calls the internal API with. */
    fun internalToken() =
        token(mapOf("aud" to listOf("vauthenticator-identity-server"), "scope" to listOf("internal:identity")))

    fun stop() = server.stop(0)
}
