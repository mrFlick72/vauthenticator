package com.vauthenticator.identity

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import com.vauthenticator.identity.support.JdbcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.Date

/** The API trusts the keys published where `identity.authorization-server.jwk-set-uri` says, and no other. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-"
    ]
)
class AuthorizationServerTokensTest {

    companion object {
        private val authorizationServerKey = RSAKeyGenerator(2048).keyID("key").generate()

        private val jwks = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/jwks") { exchange ->
                val body = JWKSet(authorizationServerKey.toPublicJWK()).toString().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun servers(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
            registry.add("identity.authorization-server.jwk-set-uri") { "http://127.0.0.1:${jwks.address.port}/jwks" }
        }

        @JvmStatic
        @AfterAll
        fun stop() = jwks.stop(0)
    }

    @LocalServerPort
    var apiPort: Int = 0

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() = JdbcUtils.resetDb()

    private fun tokenSignedWith(
        key: RSAKey,
        claimsOfTheToken: Map<String, Any> = mapOf("scope" to listOf("openid")),
        expiresAt: Instant = Instant.now().plusSeconds(60)
    ): String {
        val claims = JWTClaimsSet.Builder()
            .subject("admin")
            .expirationTime(Date.from(expiresAt))
            .apply { claimsOfTheToken.forEach { (name, value) -> claim(name, value) } }
            .build()
        return SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(), claims)
            .apply { sign(RSASSASigner(key)) }
            .serialize()
    }

    // nothing is served on the default path: 404 says the caller got past authentication
    private fun statusFor(token: String, path: String = "/api/nothing") = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort$path"))
            .header("Authorization", "Bearer $token")
            .build(),
        HttpResponse.BodyHandlers.ofString()
    ).statusCode()

    @Test
    fun `a token signed by the authorization server is accepted`() {
        assertThat(statusFor(tokenSignedWith(authorizationServerKey))).isEqualTo(404)
    }

    @Test
    fun `a token signed with another key is refused`() {
        // the same key id, so the signature is what tells them apart
        val anotherKey = RSAKeyGenerator(2048).keyID(authorizationServerKey.keyID).generate()

        assertThat(statusFor(tokenSignedWith(anotherKey))).isEqualTo(401)
    }

    @Test
    fun `an administrator's access token is accepted`() {
        val accessToken = tokenSignedWith(
            authorizationServerKey,
            mapOf("scope" to listOf("openid"), "authorities" to listOf("VAUTHENTICATOR_ADMIN"))
        )

        assertThat(statusFor(accessToken, "/api/roles")).isEqualTo(200)
    }

    @Test
    fun `a token without a scope claim is refused`() {
        val token = tokenSignedWith(authorizationServerKey, mapOf("authorities" to listOf("VAUTHENTICATOR_ADMIN")))

        assertThat(statusFor(token, "/api/roles")).isEqualTo(401)
    }

    @Test
    fun `an expired token is refused`() {
        // beyond the clock skew the validator allows
        val expired = tokenSignedWith(authorizationServerKey, expiresAt = Instant.now().minusSeconds(300))

        assertThat(statusFor(expired)).isEqualTo(401)
    }
}
