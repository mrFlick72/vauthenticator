package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AuthorizationServerStub
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

private const val AUDIENCE = "vauthenticator-identity-server"
private const val SCOPE = "internal:identity"
private const val CLIENT_ID = "the-authorization-server"
private const val UNMAPPED = "/internal/no-such-endpoint"

/** Everything under `/internal` asks for the internal token, whatever endpoint is registered there. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "identity.cors.allowed-origins=https://management.example.com"
    ]
)
class InternalApiSecurityTest {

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

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    lateinit var handlerMapping: RequestMappingHandlerMapping

    @Autowired
    lateinit var accountRepository: AccountRepository

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() = JdbcUtils.resetDb()

    private fun registeredPaths() = handlerMapping.handlerMethods.keys
        .flatMap { it.pathPatternsCondition!!.patternValues }
        .filter { it.startsWith("/internal") }
        .toSet()

    private fun send(path: String, token: String?, method: String = "POST", body: String = "{}") = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort$path"))
            .header("Content-Type", "application/json")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .method(method, HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString()
    )

    private fun everyPathAnswers(status: Int, token: String?) =
        (registeredPaths() + UNMAPPED).forEach {
            assertThat(send(it, token).statusCode()).describedAs(it).isEqualTo(status)
        }

    @Test
    fun `the endpoints of the contract are registered`() {
        assertThat(registeredPaths()).containsExactlyInAnyOrder(
            "/internal/password-check",
            "/internal/account-lookup",
            "/internal/signup",
            "/internal/reset-password-challenge",
            "/internal/password-reset",
            "/internal/email-verification",
            "/internal/mandatory-password-change"
        )
    }

    @Test
    fun `no token is refused`() = everyPathAnswers(401, null)

    @Test
    fun `the internal token passes`() {
        val token = authorizationServer.internalToken()

        // an empty body is not a request: 400 says the caller got past the check
        registeredPaths().forEach { assertThat(send(it, token).statusCode()).describedAs(it).isEqualTo(400) }
        assertThat(send(UNMAPPED, token).statusCode()).isEqualTo(404)
    }

    @Test
    fun `an administrator's token with the full access scope is refused`() = everyPathAnswers(
        403,
        authorizationServer.token(mapOf("aud" to listOf(AUDIENCE), "scope" to listOf("admin:full-access")))
    )

    @Test
    fun `an administrator's token with the administrator role is refused`() = everyPathAnswers(
        403,
        authorizationServer.token(
            mapOf("aud" to listOf(AUDIENCE), "scope" to listOf("openid"), "authorities" to listOf(VAUTHENTICATOR_ADMIN))
        )
    )

    @Test
    fun `a role named like the internal scope is refused`() = everyPathAnswers(
        403,
        authorizationServer.token(
            mapOf(
                "aud" to listOf(AUDIENCE),
                "scope" to listOf("openid"),
                "authorities" to listOf(SCOPE, "SCOPE_$SCOPE")
            )
        )
    )

    @Test
    fun `the internal scope for another audience is refused`() = everyPathAnswers(
        403,
        authorizationServer.token(mapOf("aud" to listOf("$AUDIENCE-2"), "scope" to listOf(SCOPE)))
    )

    @Test
    fun `the internal scope without an audience is refused`() =
        everyPathAnswers(403, authorizationServer.token(mapOf("scope" to listOf(SCOPE))))

    @Test
    fun `the audience without the scope is refused`() = everyPathAnswers(
        403,
        authorizationServer.token(mapOf("aud" to listOf(AUDIENCE), "scope" to listOf("$SCOPE-reader")))
    )

    @Test
    fun `an expired internal token is refused`() = everyPathAnswers(
        401,
        authorizationServer.token(
            mapOf("aud" to listOf(AUDIENCE), "scope" to listOf(SCOPE)),
            // beyond the clock skew the validator allows
            Instant.now().minusSeconds(300)
        )
    )

    // as the authorization server issues a client app's token: `user_name` is the client id, never an account holder
    private fun internalClientToken(vararg audiences: String) = authorizationServer.token(
        mapOf("aud" to audiences.toList(), "scope" to listOf(SCOPE), "user_name" to CLIENT_ID)
    )

    private fun storeAnAccount() = accountRepository.create(anAccount(), A_PASSWORD_HASH)

    private fun changeProfileWith(token: String) =
        send("/api/accounts", token, "PUT", """{"firstName": "Changed", "lastName": "Changed"}""").statusCode()

    @Test
    fun `the internal token changes no account through the API`() {
        storeAnAccount()

        // the client id first, as in every token of a client app
        assertThat(changeProfileWith(internalClientToken(CLIENT_ID, AUDIENCE))).isEqualTo(403)
        assertThat(changeProfileWith(authorizationServer.internalToken())).isEqualTo(401)
        // without it first the API takes the client id for a username, which no account has
        assertThat(changeProfileWith(internalClientToken(AUDIENCE))).isEqualTo(204)

        assertThat(accountRepository.accountFor(EMAIL)).isEqualTo(accountRepository.accountFor(EMAIL)!!.copy(
            firstName = anAccount().firstName,
            lastName = anAccount().lastName
        ))
    }

    @Test
    fun `the internal token reads nothing of the admin API`() {
        storeAnAccount()

        val response = send(
            "/api/admin/accounts/$EMAIL/email", internalClientToken(CLIENT_ID, AUDIENCE), "GET", ""
        )

        assertThat(response.statusCode()).isEqualTo(403)
    }

    @Test
    fun `no browser page can call it, and it keeps no session`() {
        val preflight = http.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort/internal/password-check"))
                .header("Origin", "https://management.example.com")
                .header("Access-Control-Request-Method", "POST")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString()
        )
        assertThat(preflight.statusCode()).isEqualTo(401)
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).isEmpty

        val response = send("/internal/password-check", authorizationServer.internalToken())
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty()
    }
}
