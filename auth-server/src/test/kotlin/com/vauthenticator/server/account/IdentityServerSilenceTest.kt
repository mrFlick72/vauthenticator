package com.vauthenticator.server.account

import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JdbcUtils
import com.vauthenticator.server.support.StubIdentityServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.web.util.UriComponentsBuilder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.net.CookieManager
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS

private const val PASSWORD = "the-account-password"
private const val CLIENT_ID = "a-client-app"
private const val CLIENT_SECRET = "a-client-secret"
private const val CALLBACK = "http://a-client-app/callback"
private const val LIMIT = 3
private const val SLOW_LIMIT = 2
private const val THREADS = 6
private const val LOGINS = 10

// shorter than the read timeout: what is answered within it did not wait for the identity server
private const val PROMPTLY = 3L

/** An identity server that takes the requests and never answers holds only some of this server's threads. */
class IdentityServerSilenceTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext
        private val identityServer = StubIdentityServer()

        @JvmStatic
        @BeforeAll
        fun startServer() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
            server = SpringApplicationBuilder(VAuthenticatorApplication::class.java).run(
                "--spring.config.additional-location=file:local/application.yml",
                "--server.port=0",
                "--management.server.port=0",
                "--server.tomcat.threads.max=$THREADS",
                "--server.tomcat.threads.min-spare=$THREADS",
                "--spring.kafka.bootstrap-servers=127.0.0.1:1",
                "--identity-server.base-url=${identityServer.baseUrl}",
                "--identity-server.read-timeout=6s",
                "--identity-server.max-concurrent-calls=$LIMIT",
                "--identity-server.max-concurrent-slow-calls=$SLOW_LIMIT"
            )
            server.getBean(KeySetUpJob::class.java).execute()
            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET))).copy(
                    withPkce = WithPkce.disabled,
                    scopes = Scopes.from(Scope.OPEN_ID, Scope.PROFILE),
                    authorizedGrantTypes = AuthorizedGrantTypes(AuthorizedGrantType.entries),
                    webServerRedirectUri = CallbackUri(CALLBACK),
                    accessTokenValidity = TokenTimeToLive(600),
                    refreshTokenValidity = TokenTimeToLive(600)
                )
            )
            identityServer.has(anAccountHolder().copy(emailVerified = true), PASSWORD)
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.close()
            identityServer.close()
        }
    }

    private class Browser(val http: HttpClient, val csrf: String)

    private val app = HttpClient.newHttpClient()
    private val address = "http://127.0.0.1:${server.environment.getProperty("local.server.port")}"

    @BeforeEach
    fun setUp() {
        identityServer.asked.clear()
    }

    @Test
    fun `the logins over the limit are told at once, and the rest of the server answers`() {
        val browsers = List(LOGINS) { aBrowser() }
        val answered = LinkedBlockingQueue<String>()

        val logins = identityServer.whileSilent {
            val logins = browsers.map { browser -> logIn(browser).thenApply { it.also(answered::add) } }

            repeat(LOGINS - SLOW_LIMIT) {
                assertThat(answered.poll(PROMPTLY, SECONDS)).describedAs("login $it").endsWith("/login?unavailable")
            }
            assertThat(get("/oauth2/jwks")).isEqualTo(200)
            assertThat(clientCredentials()).isEqualTo(200)

            // and all of it while the others were still waiting
            assertThat(logins.count { !it.isDone }).isEqualTo(SLOW_LIMIT)
            assertThat(identityServer.asked("password-check")).hasSize(SLOW_LIMIT)

            // until they give up
            logins.onEach { assertThat(it.get(30, SECONDS)).endsWith("/login?unavailable") }
        }

        assertThat(logins).hasSize(LOGINS)
        // every permit is back
        val again = List(SLOW_LIMIT) { logIn(aBrowser()) }
        assertThat(again.map { it.get(30, SECONDS) }).allSatisfy { assertThat(it).isEqualTo("$address/") }
    }

    @Test
    fun `logins that wait for their password check do not stop the account lookups`() {
        val tokens = tokens()
        val browsers = List(LOGINS) { aBrowser() }
        val answered = LinkedBlockingQueue<String>()

        identityServer.whileSilent("password-check") {
            val logins = browsers.map { browser -> logIn(browser).thenApply { it.also(answered::add) } }
            // one is told, so the others fill the limit
            assertThat(answered.poll(PROMPTLY, SECONDS)).endsWith("/login?unavailable")

            assertThat(userInfo(tokens)).isEqualTo(200)
            assertThat(refresh(tokens)).isEqualTo(200)

            assertThat(logins.count { !it.isDone }).isGreaterThanOrEqualTo(SLOW_LIMIT)
        }
    }

    @Test
    fun `the account lookups over the limit are told at once, and the rest of the server answers`() {
        val tokens = tokens()
        val answered = LinkedBlockingQueue<Int>()

        identityServer.whileSilent {
            val requests = List(LIMIT + 2) {
                app.sendAsync(userInfoRequest(tokens).build(), BodyHandlers.discarding())
                    .thenApply { it.statusCode().also(answered::add) }
            }

            repeat(2) { assertThat(answered.poll(PROMPTLY, SECONDS)).isEqualTo(503) }
            assertThat(get("/oauth2/jwks")).isEqualTo(200)
            assertThat(clientCredentials()).isEqualTo(200)
            assertThat(requests.count { !it.isDone }).isEqualTo(LIMIT)
        }
    }

    private fun aBrowser(): Browser {
        val http = HttpClient.newBuilder().cookieHandler(CookieManager()).build()
        val page = http.send(request("/login").header("Accept", "text/html").build(), BodyHandlers.ofString()).body()
        return Browser(http, Regex("""id="csrfToken"[^>]*>([^<]+)<""").find(page)!!.groupValues[1])
    }

    private fun logIn(browser: Browser): CompletableFuture<String> = browser.http
        .sendAsync(
            form("/login", "username" to EMAIL, "password" to PASSWORD, "_csrf" to browser.csrf).build(),
            BodyHandlers.discarding()
        )
        .thenApply { it.headers().firstValue("Location").orElse("status ${it.statusCode()}") }

    private fun tokens(): JsonNode {
        val browser = aBrowser()
        logIn(browser).get(30, SECONDS)
        val authorized = browser.http.send(
            request("/oauth2/authorize?response_type=code&scope=openid%20profile&client_id=$CLIENT_ID&redirect_uri=$CALLBACK")
                .header("Accept", "text/html").build(),
            BodyHandlers.discarding()
        ).headers().firstValue("Location").get()
        val code = UriComponentsBuilder.fromUriString(authorized).build().queryParams.getFirst("code")!!
        return ObjectMapper().readTree(
            promptly(token("grant_type" to "authorization_code", "code" to code, "redirect_uri" to CALLBACK)).body()
        )
    }

    private fun refresh(tokens: JsonNode) = promptly(
        token("grant_type" to "refresh_token", "refresh_token" to tokens["refresh_token"].asString())
    ).statusCode()

    private fun userInfo(tokens: JsonNode) = promptly(userInfoRequest(tokens)).statusCode()

    private fun userInfoRequest(tokens: JsonNode) =
        request("/userinfo").header("Authorization", "Bearer ${tokens["access_token"].asString()}")

    private fun get(path: String) = promptly(request(path)).statusCode()

    private fun clientCredentials() =
        promptly(token("grant_type" to "client_credentials", "scope" to "profile")).statusCode()

    private fun token(vararg form: Pair<String, String>) = form("/oauth2/token", *form).header(
        "Authorization", "Basic " + Base64.getEncoder().encodeToString("$CLIENT_ID:$CLIENT_SECRET".toByteArray())
    )

    private fun promptly(request: HttpRequest.Builder): HttpResponse<String> =
        app.send(request.timeout(Duration.ofSeconds(PROMPTLY)).build(), BodyHandlers.ofString())

    private fun request(path: String) = HttpRequest.newBuilder(URI("$address$path"))

    private fun form(path: String, vararg form: Pair<String, String>) = request(path)
        .header("Accept", "text/html,application/json")
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString(form.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, Charsets.UTF_8)}" }))
}
