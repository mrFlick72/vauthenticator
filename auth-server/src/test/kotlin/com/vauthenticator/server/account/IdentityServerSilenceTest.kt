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
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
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
private const val LIMIT = 3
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
                "--identity-server.max-concurrent-calls=$LIMIT"
            )
            server.getBean(KeySetUpJob::class.java).execute()
            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET)))
            )
            identityServer.has(anAccountHolder(), PASSWORD)
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.close()
            identityServer.close()
        }
    }

    private class Browser(val http: HttpClient, val csrf: String)

    private val address = "http://127.0.0.1:${server.environment.getProperty("local.server.port")}"

    @Test
    fun `the logins over the limit are told at once, and the rest of the server answers`() {
        val browsers = List(LOGINS) { aBrowser() }
        val answered = LinkedBlockingQueue<String>()

        val logins = identityServer.whileSilent {
            val logins = browsers.map { browser -> logIn(browser).thenApply { it.also(answered::add) } }

            repeat(LOGINS - LIMIT) {
                assertThat(answered.poll(PROMPTLY, SECONDS)).describedAs("login $it").endsWith("/login?unavailable")
            }
            assertThat(get("/oauth2/jwks")).isEqualTo(200)
            assertThat(clientCredentials()).isEqualTo(200)

            // and all of it while the others were still waiting
            assertThat(logins.count { !it.isDone }).isEqualTo(LIMIT)
            assertThat(identityServer.asked("password-check")).hasSize(LIMIT)

            // until they give up
            logins.onEach { assertThat(it.get(30, SECONDS)).endsWith("/login?unavailable") }
        }

        assertThat(logins).hasSize(LOGINS)
        // every permit is back
        val again = List(LIMIT) { logIn(aBrowser()) }
        assertThat(again.map { it.get(30, SECONDS) }).allSatisfy { assertThat(it).isEqualTo("$address/") }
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

    private fun get(path: String) = promptly(request(path))

    private fun clientCredentials() = promptly(
        form("/oauth2/token", "grant_type" to "client_credentials", "scope" to "profile").header(
            "Authorization", "Basic " + Base64.getEncoder().encodeToString("$CLIENT_ID:$CLIENT_SECRET".toByteArray())
        )
    )

    private fun promptly(request: HttpRequest.Builder): Int {
        val response: HttpResponse<Void> = HttpClient.newHttpClient()
            .send(request.timeout(Duration.ofSeconds(PROMPTLY)).build(), BodyHandlers.discarding())
        return response.statusCode()
    }

    private fun request(path: String) = HttpRequest.newBuilder(URI("$address$path"))

    private fun form(path: String, vararg form: Pair<String, String>) = request(path)
        .header("Accept", "text/html,application/json")
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString(form.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, Charsets.UTF_8)}" }))
}
