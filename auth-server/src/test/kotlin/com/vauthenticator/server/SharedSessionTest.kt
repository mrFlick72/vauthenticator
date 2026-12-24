package com.vauthenticator.server

import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JdbcUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.data.redis.connection.RedisConnection
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.web.util.UriComponentsBuilder
import java.net.CookieManager
import java.net.HttpCookie
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.util.*

private const val PASSWORD = "the-account-password"
private const val MISTYPED_PASSWORD = "the-account-passwrod"
private const val CLIENT_ID = "a-client-app"
private const val CLIENT_SECRET = "a-client-secret"
private const val CALLBACK = "http://a-client-app/callback"

/** Two replicas of the whole server, behind a load balancer that sends each request to either of them. */
class SharedSessionTest {

    companion object {
        private lateinit var oneServer: ConfigurableApplicationContext
        private lateinit var anotherServer: ConfigurableApplicationContext

        @JvmStatic
        @BeforeAll
        fun startServers() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
            oneServer = aServer()
            anotherServer = aServer()

            val encoder = oneServer.getBean(VAuthenticatorPasswordEncoder::class.java)
            oneServer.getBean(KeySetUpJob::class.java).execute()
            oneServer.getBean(AccountRepository::class.java).create(
                anAccount().copy(
                    password = encoder.encode(PASSWORD), emailVerified = true,
                    accountNonExpired = true, accountNonLocked = true, credentialsNonExpired = true
                )
            )
            oneServer.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET))).copy(
                    withPkce = WithPkce.disabled,
                    scopes = Scopes.from(Scope.OPEN_ID),
                    authorizedGrantTypes = AuthorizedGrantTypes.from(AuthorizedGrantType.AUTHORIZATION_CODE),
                    webServerRedirectUri = CallbackUri(CALLBACK),
                    accessTokenValidity = TokenTimeToLive(600),
                    postLogoutRedirectUri = PostLogoutRedirectUri(CALLBACK)
                )
            )
        }

        @JvmStatic
        @AfterAll
        fun stopServers() {
            oneServer.close()
            anotherServer.close()
        }

        private fun aServer() = SpringApplicationBuilder(VAuthenticatorApplication::class.java).run(
            "--spring.config.additional-location=file:local/application.yml",
            "--server.port=0",
            "--management.server.port=0",
            "--spring.kafka.bootstrap-servers=127.0.0.1:1",
            "--server.servlet.session.timeout=2h"
        )
    }

    /** A browser sends its cookies to both servers: they have the same host, and cookies ignore the port. */
    private val cookies = CookieManager()
    private val browser = HttpClient.newBuilder().cookieHandler(cookies).build()

    @BeforeEach
    fun forgetSessions() {
        redis { it.serverCommands().flushDb() }
    }

    @Test
    fun `a login started on a server goes on, and out, on another`() {
        assertThat(authorizeOn(oneServer).location()).endsWith("/login")

        assertThat(logInOn(anotherServer, PASSWORD).location()).contains("/oauth2/authorize")

        val authorized = authorizeOn(oneServer).location()
        assertThat(authorized).startsWith("$CALLBACK?").contains("code=", "session_state=")

        val idToken = idTokenFrom(anotherServer, authorized)
        assertThat(claimsOf(idToken)).contains("\"sid\"", "\"auth_time\"")

        assertThat(logOutOn(oneServer, idToken).location()).startsWith(CALLBACK)
        assertThat(authorizeOn(oneServer).location()).endsWith("/login")
        assertThat(authorizeOn(anotherServer).location()).endsWith("/login")
    }

    @Test
    fun `a session lives in Redis for the configured time`() {
        authorizeOn(oneServer)

        val sessions = redis { redis ->
            redis.keyCommands().keys("spring:session:*".toByteArray())!!.map { redis.keyCommands().ttl(it)!! }
        }
        assertThat(sessions).hasSize(1).allSatisfy { assertThat(it).isBetween(7100, 7200) }
    }

    @Test
    fun `a password typed at login, right or wrong, is never stored`() {
        authorizeOn(oneServer)
        assertThat(logInOn(oneServer, MISTYPED_PASSWORD).location()).endsWith("/login?error")
        assertThat(get(oneServer, "/login?error").body()).containsPattern("""id="hasServerSideErrors"[^>]*>true<""")
        assertThat(everythingInRedis()).contains("SPRING_SECURITY_LAST_EXCEPTION").doesNotContain(MISTYPED_PASSWORD)

        logInOn(oneServer, PASSWORD)
        assertThat(everythingInRedis()).contains(EMAIL).doesNotContain(PASSWORD, "\$2a\$")
    }

    @Test
    fun `a browser with only the cookie of a previous version can log in and out`() {
        cookies.cookieStore.add(URI("http://127.0.0.1"), HttpCookie("JSESSIONID", "a-session-of-the-past").apply { path = "/" })

        authorizeOn(oneServer)
        logInOn(oneServer, PASSWORD)
        val idToken = idTokenFrom(oneServer, authorizeOn(oneServer).location())
        cookies.cookieStore.cookies.filter { it.name != "JSESSIONID" }.forEach { cookies.cookieStore.remove(null, it) }

        assertThat(logOutOn(oneServer, idToken).location()).startsWith(CALLBACK)
    }

    @Test
    fun `a session another version stored in a way this one cannot read asks to log in again`() {
        authorizeOn(oneServer)
        logInOn(oneServer, PASSWORD)
        assertThat(authorizeOn(oneServer).location()).startsWith(CALLBACK)

        redis { redis ->
            val session = redis.keyCommands().keys("spring:session:sessions:*".toByteArray())!!.single()
            val login = "sessionAttr:SPRING_SECURITY_CONTEXT".toByteArray()
            assertThat(redis.hashCommands().hExists(session, login)).isTrue()
            redis.hashCommands().hSet(session, login, "from another version".toByteArray())
        }

        assertThat(authorizeOn(oneServer).location()).endsWith("/login")
        logInOn(oneServer, PASSWORD)
        assertThat(authorizeOn(oneServer).location()).startsWith(CALLBACK)
    }

    private fun authorizeOn(server: ConfigurableApplicationContext) = get(
        server, "/oauth2/authorize?response_type=code&scope=openid&client_id=$CLIENT_ID&redirect_uri=$CALLBACK"
    )

    private fun logInOn(server: ConfigurableApplicationContext, password: String): HttpResponse<String> {
        val csrf = Regex("""id="csrfToken"[^>]*>([^<]+)<""").find(get(server, "/login").body())!!.groupValues[1]
        return post(server, "/login", mapOf("username" to EMAIL, "password" to password, "_csrf" to csrf))
    }

    private fun idTokenFrom(server: ConfigurableApplicationContext, callback: String): String {
        val code = UriComponentsBuilder.fromUriString(callback).build().queryParams.getFirst("code")!!
        val credentials = Base64.getEncoder().encodeToString("$CLIENT_ID:$CLIENT_SECRET".toByteArray())
        // sent by the client app, which has no cookies
        val tokens = HttpClient.newHttpClient().send(
            formTo(server, "/oauth2/token", mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to CALLBACK))
                .header("Authorization", "Basic $credentials").build(),
            BodyHandlers.ofString()
        ).body()
        return Regex(""""id_token":"([^"]+)"""").find(tokens)?.groupValues?.get(1) ?: error("no ID token in $tokens")
    }

    private fun claimsOf(idToken: String) = String(Base64.getUrlDecoder().decode(idToken.split(".")[1]))

    private fun logOutOn(server: ConfigurableApplicationContext, idToken: String) =
        get(server, "/connect/logout?id_token_hint=$idToken&post_logout_redirect_uri=$CALLBACK")

    private fun get(server: ConfigurableApplicationContext, path: String) =
        browser.send(HttpRequest.newBuilder(server.uri(path)).header("Accept", "text/html").build(), BodyHandlers.ofString())

    private fun post(server: ConfigurableApplicationContext, path: String, form: Map<String, String>) =
        browser.send(formTo(server, path, form).build(), BodyHandlers.ofString())

    private fun formTo(server: ConfigurableApplicationContext, path: String, form: Map<String, String>) =
        HttpRequest.newBuilder(server.uri(path))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString(form.map { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }.joinToString("&")))

    private fun ConfigurableApplicationContext.uri(path: String) =
        URI("http://127.0.0.1:${environment.getProperty("local.server.port")}$path")

    private fun HttpResponse<String>.location() =
        headers().firstValue("Location").orElseGet { "no redirect: ${statusCode()} ${body().take(300)}" }

    private fun everythingInRedis() = redis { redis ->
        redis.keyCommands().keys("*".toByteArray())!!
            .filter { redis.keyCommands().type(it)?.code() == "hash" }
            .flatMap { redis.hashCommands().hGetAll(it)!!.entries }
            .joinToString("\n") { String(it.key, Charsets.ISO_8859_1) + "=" + String(it.value, Charsets.ISO_8859_1) }
    }

    private fun <T> redis(use: (RedisConnection) -> T): T =
        oneServer.getBean(RedisConnectionFactory::class.java).connection.use(use)
}
