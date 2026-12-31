package com.vauthenticator.identity

import com.vauthenticator.identity.support.AuthorizationServerStub
import com.vauthenticator.identity.support.JdbcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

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
        private val authorizationServer = AuthorizationServerStub()

        @JvmStatic
        @DynamicPropertySource
        fun servers(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
            registry.add("identity.authorization-server.jwk-set-uri") { authorizationServer.jwkSetUri }
        }

        @JvmStatic
        @AfterAll
        fun stop() = authorizationServer.stop()
    }

    @LocalServerPort
    var apiPort: Int = 0

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() = JdbcUtils.resetDb()

    // nothing is served on the default path: 404 says the caller got past authentication
    private fun statusFor(token: String, path: String = "/api/nothing") = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort$path"))
            .header("Authorization", "Bearer $token")
            .build(),
        HttpResponse.BodyHandlers.ofString()
    ).statusCode()

    private fun aToken(claims: Map<String, Any> = mapOf("scope" to listOf("openid"))) =
        authorizationServer.token(claims)

    @Test
    fun `a token signed by the authorization server is accepted`() {
        assertThat(statusFor(aToken())).isEqualTo(404)
    }

    @Test
    fun `a token signed with another key is refused`() {
        // the same key id, so the signature is what tells them apart
        val anotherServer = AuthorizationServerStub()

        assertThat(statusFor(anotherServer.token(mapOf("scope" to listOf("openid"))))).isEqualTo(401)

        anotherServer.stop()
    }

    @Test
    fun `an administrator's access token is accepted`() {
        val accessToken =
            aToken(mapOf("scope" to listOf("openid"), "authorities" to listOf("VAUTHENTICATOR_ADMIN")))

        assertThat(statusFor(accessToken, "/api/roles")).isEqualTo(200)
    }

    @Test
    fun `a token without a scope claim is refused`() {
        val token = aToken(mapOf("authorities" to listOf("VAUTHENTICATOR_ADMIN")))

        assertThat(statusFor(token, "/api/roles")).isEqualTo(401)
    }

    @Test
    fun `an expired token is refused`() {
        // beyond the clock skew the validator allows
        val expired =
            authorizationServer.token(mapOf("scope" to listOf("openid")), Instant.now().minusSeconds(300))

        assertThat(statusFor(expired)).isEqualTo(401)
    }
}
