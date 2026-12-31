package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.config.InternalEndPoint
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
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.web.servlet.mvc.method.RequestMappingInfo
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

private const val AUDIENCE = "vauthenticator-identity-server"
private const val SCOPE = "internal:identity"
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
    lateinit var handlerMappings: List<RequestMappingHandlerMapping>

    @Autowired
    lateinit var accountRepository: AccountRepository

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() = JdbcUtils.resetDb()

    private fun patternsOf(mapping: RequestMappingInfo) = mapping.pathPatternsCondition!!.patternValues

    private fun registeredPaths() = handlerMappings.flatMap { it.handlerMethods.keys }
        .flatMap { patternsOf(it) }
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

    // the internal token names no account holder and no client app
    @Test
    fun `a token with a user name is refused, whatever the name`() = listOf("the-authorization-server", EMAIL, "")
        .forEach {
            everyPathAnswers(
                403,
                authorizationServer.token(
                    mapOf("aud" to listOf(AUDIENCE), "scope" to listOf(SCOPE), "user_name" to it)
                )
            )
        }

    @Test
    fun `an expired internal token is refused`() = everyPathAnswers(
        401,
        authorizationServer.token(
            mapOf("aud" to listOf(AUDIENCE), "scope" to listOf(SCOPE)),
            // beyond the clock skew the validator allows
            Instant.now().minusSeconds(300)
        )
    )

    private fun storeAnAccount() = accountRepository.create(anAccount(), A_PASSWORD_HASH)

    @Test
    fun `the internal token changes no account through the API`() {
        storeAnAccount()

        val response = send(
            "/api/accounts", authorizationServer.internalToken(), "PUT",
            """{"firstName": "Changed", "lastName": "Changed"}"""
        )

        assertThat(response.statusCode()).isEqualTo(401)
        assertThat(accountRepository.accountFor(EMAIL)!!.firstName).isEqualTo(anAccount().firstName)
    }

    @Test
    fun `the internal token reads nothing of the admin API`() {
        storeAnAccount()

        val response = send("/api/admin/accounts/$EMAIL/email", authorizationServer.internalToken(), "GET", "")

        assertThat(response.statusCode()).isEqualTo(403)
    }

    @Test
    fun `every endpoint is part of the REST API or of the internal one`() {
        // /error is Spring Boot's own
        val paths = handlerMappings.flatMap { it.handlerMethods.entries }
            .filterNot { it.value.beanType == BasicErrorController::class.java }
            .flatMap { patternsOf(it.key) }

        assertThat(paths).isNotEmpty.allMatch { it.startsWith("/api/") || it.startsWith("/internal/") }
    }

    @Test
    fun `every internal endpoint is under the internal path`() {
        val paths = handlerMappings.flatMap { it.handlerMethods.entries }
            .filter { AnnotatedElementUtils.hasAnnotation(it.value.beanType, InternalEndPoint::class.java) }
            .flatMap { patternsOf(it.key) }

        assertThat(paths).isNotEmpty.allMatch { it.startsWith("/internal/") }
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
