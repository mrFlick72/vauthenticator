package com.vauthenticator.server.account.adapter.restclient

import com.nimbusds.jwt.SignedJWT
import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.JdbcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.*

private const val CLIENT_ID = "an-administrator"
private const val CLIENT_SECRET = "a-client-secret"

/** The internal token of the whole server: the identity server accepts it, and this server's own APIs do not. */
class InternalTokenOnTheServerTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext

        @JvmStatic
        @BeforeAll
        fun startServer() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
            server = SpringApplicationBuilder(VAuthenticatorApplication::class.java).run(
                "--spring.config.additional-location=file:local/application.yml",
                "--server.port=0",
                "--management.server.port=0",
                "--spring.kafka.bootstrap-servers=127.0.0.1:1"
            )
            server.getBean(KeySetUpJob::class.java).execute()
            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET))).copy(
                    scopes = Scopes.from(Scope.ADMIN_FULL_ACCESS), accessTokenValidity = TokenTimeToLive(600)
                )
            )
        }

        @JvmStatic
        @AfterAll
        fun stopServer() = server.close()
    }

    private val http = HttpClient.newHttpClient()
    private val address = "http://localhost:${server.environment.getProperty("local.server.port")}"
    private val internalToken = server.getBean(InternalTokenFactory::class.java).token()

    // what `identity-server` checks: the keys of this server's JWKS (WebSecurityConfig), then the claims
    // (InternalApiSecurityConfig). Its own tests call it with a token made from the same example
    @Test
    fun `it is the example of the identity server, signed with a key of this server`() {
        val token = NimbusJwtDecoder.withJwkSetUri("$address/oauth2/jwks").build().decode(internalToken)
        val example = ObjectMapper().readTree(IdentityServerMock.example("internal-token"))
        val (header, claims) = internalToken.split(".").take(2)
            .map { ObjectMapper().readTree(Base64.getUrlDecoder().decode(it)) }
        fun lifetimeIn(claims: JsonNode) = claims["exp"].asLong() - claims["iat"].asLong()

        assertThat(header.propertyNames()).containsExactlyInAnyOrderElementsOf(example["header"].propertyNames())
        assertThat(header["alg"]).isEqualTo(example["header"]["alg"])
        assertThat(claims.propertyNames()).containsExactlyInAnyOrderElementsOf(example["claims"].propertyNames())
        listOf("aud", "scope").forEach { assertThat(claims[it]).describedAs(it).isEqualTo(example["claims"][it]) }
        assertThat(lifetimeIn(claims)).isEqualTo(lifetimeIn(example["claims"]))
        assertThat(token.getClaimAsString("iss"))
            .isEqualTo(SignedJWT.parse(aClientAppToken()).jwtClaimsSet.issuer).isNotBlank()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `this server's own APIs refuse it`(output: CapturedOutput) {
        val requests = listOf(
            Triple("POST", "/api/accounts", "{}"),
            Triple("GET", "/api/mfa/enrollment", ""),
            Triple("GET", "/userinfo", ""),
            Triple("GET", "/api/keys", ""),
            Triple("GET", "/api/client-applications", ""),
            Triple("DELETE", "/api/client-applications/$CLIENT_ID", "")
        )

        requests.forEach { (method, path, body) ->
            assertThat(send(method, path, internalToken, body)).describedAs("$method $path").isEqualTo(401)
        }

        assertThat(send("GET", "/api/client-applications", aClientAppToken())).isEqualTo(200)
        assertThat(output.all).doesNotContain(internalToken)
    }

    @Test
    fun `an Administrator saving a client app with its scope is answered 400`() {
        fun aClientAppWith(scope: String) = """
            {
              "clientAppName": "another", "secret": "a-secret", "withPkce": false, "confidential": true,
              "storePassword": true, "scopes": ["openid", "$scope"], "authorizedGrantTypes": ["client_credentials"],
              "webServerRedirectUri": "", "allowedOrigins": ["*"], "accessTokenValidity": 60, "refreshTokenValidity": 60,
              "postLogoutRedirectUri": "", "logoutUri": ""
            }
            """
        val path = "/api/client-applications/another"

        assertThat(send("PUT", path, aClientAppToken(), aClientAppWith("internal:identity"))).isEqualTo(400)
        assertThat(server.getBean(ClientApplicationRepository::class.java).findOne(ClientAppId("another"))).isNull()

        assertThat(send("PUT", path, aClientAppToken(), aClientAppWith("internal:other"))).isEqualTo(204)
    }

    private fun send(method: String, path: String, token: String, body: String = "") = http.send(
        HttpRequest.newBuilder(URI("$address$path"))
            .header("Content-Type", "application/json").header("Authorization", "Bearer $token")
            .method(method, HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.discarding()
    ).statusCode()

    private fun aClientAppToken(): String {
        val credentials = Base64.getEncoder().encodeToString("$CLIENT_ID:$CLIENT_SECRET".toByteArray())
        val response = http.send(
            HttpRequest.newBuilder(URI("$address/oauth2/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Authorization", "Basic $credentials")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials&scope=admin:full-access"))
                .build(),
            HttpResponse.BodyHandlers.ofString()
        )
        return ObjectMapper().readTree(response.body())["access_token"].asString()
    }
}
