package com.vauthenticator.server.account

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.account.domain.AccountMandatoryAction.RESET_PASSWORD
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.mfa.domain.MfaMethod
import com.vauthenticator.server.mfa.domain.MfaMethodsEnrollment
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
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.PayloadApplicationEvent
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
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList

private const val PASSWORD = "the-account-password"
private const val CLIENT_ID = "a-client-app"
private const val MFA_CLIENT_ID = "an-mfa-client-app"
private const val CLIENT_SECRET = "a-client-secret"
private const val CALLBACK = "http://a-client-app/callback"
private const val APP_ORIGIN = "http://a-client-app"
private const val UNAVAILABLE = "The service is not available right now: try again in a few minutes"
private const val UNAVAILABLE_IT = "Il servizio non è al momento disponibile: riprova tra qualche minuto"

/**
 * The whole server while the identity server does not answer: nobody is told of a wrong password, code or ticket,
 * nothing is used up, and what was asked works once the identity server is back.
 */
class IdentityServerOutageTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext
        private val identityServer = StubIdentityServer()
        private val events = CopyOnWriteArrayList<VAuthenticatorEvent>()

        @JvmStatic
        @BeforeAll
        fun startServer() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
            // the server starts without an identity server
            server = identityServer.whileStopped {
                SpringApplicationBuilder(VAuthenticatorApplication::class.java).run(
                    "--spring.config.additional-location=file:local/application.yml",
                    "--server.port=0",
                    "--management.server.port=0",
                    "--spring.kafka.bootstrap-servers=127.0.0.1:1",
                    "--identity-server.base-url=${identityServer.baseUrl}"
                )
            }
            server.addApplicationListener(ApplicationListener<PayloadApplicationEvent<*>> { event ->
                (event.payload as? VAuthenticatorEvent)?.let(events::add)
            })
            server.getBean(KeySetUpJob::class.java).execute()
            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(
                    ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET)),
                    allowedOrigins = AllowedOrigins.from(AllowedOrigin(APP_ORIGIN))
                ).copy(
                    withPkce = WithPkce.disabled,
                    scopes = Scopes.from(
                        Scope.OPEN_ID, Scope.PROFILE, Scope.SIGN_UP, Scope.RESET_PASSWORD, Scope.MFA_ENROLLMENT
                    ),
                    authorizedGrantTypes = AuthorizedGrantTypes(AuthorizedGrantType.entries),
                    webServerRedirectUri = CallbackUri(CALLBACK),
                    postLogoutRedirectUri = PostLogoutRedirectUri(CALLBACK),
                    accessTokenValidity = TokenTimeToLive(600),
                    refreshTokenValidity = TokenTimeToLive(600)
                )
            )
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(MFA_CLIENT_ID)).copy(
                    withPkce = WithPkce.disabled,
                    scopes = Scopes.from(Scope.OPEN_ID, Scope.MFA_ALWAYS),
                    authorizedGrantTypes = AuthorizedGrantTypes.from(AuthorizedGrantType.AUTHORIZATION_CODE),
                    webServerRedirectUri = CallbackUri(CALLBACK)
                )
            )
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.close()
            identityServer.close()
        }
    }

    private class Answer(val status: Int, val location: String?, val body: String, val origin: String?, val type: String?)

    private val browser = HttpClient.newBuilder().cookieHandler(CookieManager()).build()
    private val app = HttpClient.newHttpClient()
    private val json = ObjectMapper()
    private val address = "http://127.0.0.1:${server.environment.getProperty("local.server.port")}"
    private val account: AccountHolder = anAccountHolder().copy(groups = setOf("A_GROUP"), emailVerified = true)

    @BeforeEach
    fun setUp() {
        identityServer.has(account, PASSWORD)
        events.clear()
    }

    @Test
    fun `a login says the service is unavailable, not that the password is wrong`() {
        authorize()
        events.clear()
        val csrf = csrf()

        val login = identityServer.whileStopped { logIn(csrf) }

        assertThat(login.location).endsWith("/login?unavailable")
        assertThat(events).isEmpty()
        assertThat(loginPage("/login?unavailable", "en")).contains(UNAVAILABLE, """>true<""")
        assertThat(loginPage("/login?unavailable", "it")).contains(UNAVAILABLE_IT, """>true<""")
        assertThat(loginPage("/login", "en")).doesNotContain(""""feedback":"$UNAVAILABLE"""")

        assertThat(logIn(csrf()).location).contains("/oauth2/authorize")
        assertThat(codeFrom(authorize())).isNotBlank()
    }

    @Test
    fun `an authorization request with a pending password change gets 503, not a code`() {
        logIn(csrf())
        identityServer.has(account.copy(mandatoryAction = RESET_PASSWORD), PASSWORD)

        val answer = identityServer.whileStopped(::authorize)

        assertUnavailablePage(answer)
        assertThat(authorize().location).endsWith("/change-password")
    }

    @Test
    fun `a code and a refresh token get 503 and work again after the outage`() {
        logIn(csrf())
        val code = codeFrom(authorize())

        assertUnavailableJson(identityServer.whileStopped { exchange(code) })
        val tokens = exchange(code).json()
        assertThat(groupsOf(tokens)).containsExactly("A_GROUP")

        val refused = identityServer.whileStopped { refresh(tokens) }
        assertUnavailableJson(refused)
        assertThat(refused.origin).isEqualTo(APP_ORIGIN)
        assertThat(groupsOf(refresh(tokens).json())).containsExactly("A_GROUP")
        assertThat(events.map { it.toString() }).noneMatch { it.contains("Failure") }
    }

    @Test
    fun `userinfo gets 503`() {
        val token = accessToken()
        events.clear()

        val answer = identityServer.whileStopped { bearer("GET", "/userinfo", token) }

        assertUnavailableJson(answer)
        assertThat(answer.origin).isEqualTo(APP_ORIGIN)
        assertThat(events).isEmpty()
        assertThat(bearer("GET", "/userinfo", token).status).isEqualTo(200)
    }

    @Test
    fun `userinfo refuses as before`() {
        val withoutOpenId = form("/oauth2/token", "grant_type" to "client_credentials", "scope" to "profile")
            .json()["access_token"].asString()

        val refused = bearer("GET", "/userinfo", withoutOpenId)
        assertThat(refused.status to refused.json()["error"].asString()).isEqualTo(403 to "insufficient_scope")

        val withOpenId = form("/oauth2/token", "grant_type" to "client_credentials", "scope" to "openid")
            .json()["access_token"].asString()
        val withoutIdToken = bearer("GET", "/userinfo", withOpenId)
        assertThat(withoutIdToken.status to withoutIdToken.json()["error"].asString()).isEqualTo(401 to "invalid_token")
    }

    @Test
    fun `userinfo of an account that is gone is refused as before`() {
        val token = accessToken()
        identityServer.forgets(EMAIL)

        val refused = bearer("GET", "/userinfo", token)

        assertThat(refused.status to refused.json()["error"].asString()).isEqualTo(400 to "invalid_request")
    }

    @Test
    fun `client credentials still get a token`() {
        val answer = identityServer.whileStopped {
            form("/oauth2/token", "grant_type" to "client_credentials", "scope" to "profile")
        }

        assertThat(answer.status).isEqualTo(200)
    }

    @Test
    fun `a logout works`() {
        logIn(csrf())
        val idToken = exchange(codeFrom(authorize())).json()["id_token"].asString()

        val logout = identityServer.whileStopped {
            page("/connect/logout?id_token_hint=$idToken&post_logout_redirect_uri=$CALLBACK")
        }

        assertThat(logout.location).startsWith(CALLBACK)
        assertThat(authorize().location).endsWith("/login")
    }

    @Test
    fun `an mfa code is neither asked for nor refused`() {
        logIn(csrf())
        val csrf = csrf("/mfa-challenge")
        events.clear()

        val (sent, answered) = identityServer.whileStopped {
            page("/mfa-challenge/send") to browserForm("/mfa-challenge", "mfa-code" to "123456", "_csrf" to csrf)
        }

        assertUnavailablePage(sent)
        assertUnavailablePage(answered)
        assertThat(events).isEmpty()
    }

    @Test
    fun `a page that asks for another mfa code gets 503`() {
        logIn(csrf())
        val pending =
            page("/oauth2/authorize?response_type=code&scope=openid&client_id=$MFA_CLIENT_ID&redirect_uri=$CALLBACK")
        assertThat(pending.location).endsWith("/mfa-challenge/send")
        events.clear()

        val answer = identityServer.whileStopped { api("PUT", "/api/mfa/challenge", "") }

        assertUnavailableJson(answer)
        assertThat(events).isEmpty()
    }

    @Test
    fun `the mfa devices are neither told, changed nor used up`() {
        val token = accessToken("openid profile mfa:enrollment")
        val ticket = server.getBean(MfaMethodsEnrollment::class.java)
            .enroll(EMAIL, MfaMethod.EMAIL_MFA_METHOD, "another@domain.com", ClientAppId(CLIENT_ID), false).content
        val before = mfaState(ticket)
        events.clear()

        val answers = identityServer.whileStopped {
            listOf(
                bearer("GET", "/api/mfa/enrollment", token),
                bearer(
                    "POST", "/api/mfa/enrollment", token,
                    """{"mfaChannel":"one@domain.com","mfaMethod":"EMAIL_MFA_METHOD"}"""
                ),
                bearer("PUT", "/api/mfa/device", token, """{"mfaDeviceId":"a-device"}"""),
                bearer("DELETE", "/api/mfa/enrollment/a-device", token),
                bearer("POST", "/api/mfa/associate", token, """{"ticket":"$ticket","code":"123456"}""")
            )
        }

        answers.forEach(::assertUnavailableJson)
        assertThat(mfaState(ticket)).isEqualTo(before)
        assertThat(events).isEmpty()
        // the same ticket still has its first attempt
        assertThat(bearer("POST", "/api/mfa/associate", token, """{"ticket":"$ticket","code":"123456"}""").status)
            .isEqualTo(422)
    }

    @Test
    fun `a mandatory password change is not refused, and still pending`() {
        logIn(csrf())
        identityServer.has(account.copy(mandatoryAction = RESET_PASSWORD), PASSWORD)
        authorize()
        val csrf = csrf("/change-password")
        events.clear()

        val answer = identityServer.whileStopped {
            browserForm("/change-password", "new-password" to "a-new-password", "_csrf" to csrf)
        }

        assertUnavailablePage(answer)
        assertThat(events).isEmpty()
        assertThat(authorize().location).endsWith("/change-password")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `a signup, a reset and a verification link get 503, and the log does not tell whose`(output: CapturedOutput) {
        authorize()

        val (signUp, challenge, reset, verification) = identityServer.whileStopped {
            listOf(
                api("POST", "/api/accounts", """{"email":"new@domain.com","password":"A_Passw0rd!","firstName":"A","lastName":"B"}"""),
                api("PUT", "/api/reset-password-challenge", """{"email":"new@domain.com"}"""),
                api("PUT", "/api/reset-password/a-secret-ticket", """{"newPassword":"A_Passw0rd!"}"""),
                page("/email-verify/a-secret-ticket")
            )
        }

        listOf(signUp, challenge, reset).forEach(::assertUnavailableJson)
        assertUnavailablePage(verification)
        assertThat(output.all).contains("signup: no answer")
            .doesNotContain("new@domain.com", "A_Passw0rd!", "a-secret-ticket")
    }

    private fun assertUnavailableJson(answer: Answer) {
        assertThat(answer.status).describedAs(answer.body).isEqualTo(503)
        assertThat(answer.type).startsWith("application/json")
        assertThat(answer.json()["error"].asString()).isEqualTo("temporarily_unavailable")
        assertThat(answer.body).doesNotContain("identity", EMAIL)
    }

    private fun assertUnavailablePage(answer: Answer) {
        assertThat(answer.status).isEqualTo(503)
        assertThat(answer.location).isNull()
        assertThat(answer.type).startsWith("text/html")
    }

    private fun mfaState(ticket: String) = JdbcUtils.jdbcClient
        .sql("SELECT (SELECT count(*) FROM MFA_ACCOUNT_METHODS) AS devices, t.* FROM TICKET t WHERE t.ticket = :ticket")
        .param("ticket", ticket).query().singleRow().toString()

    private fun authorize() = page(
        "/oauth2/authorize?response_type=code&scope=openid%20profile&client_id=$CLIENT_ID&redirect_uri=$CALLBACK"
    )

    private fun codeFrom(authorized: Answer) =
        UriComponentsBuilder.fromUriString(authorized.location!!).build().queryParams.getFirst("code")!!

    private fun csrf(path: String = "/login") =
        Regex("""id="csrfToken"[^>]*>([^<]+)<""").find(page(path).body)!!.groupValues[1]

    private fun loginPage(path: String, language: String) =
        browser.ask(request(path).header("Accept", "text/html").header("Accept-Language", language)).body
            .replace("&quot;", "\"")

    private fun logIn(csrf: String) =
        browserForm("/login", "username" to EMAIL, "password" to PASSWORD, "_csrf" to csrf)

    private fun accessToken(scope: String = "openid profile"): String {
        logIn(csrf())
        val authorized = page(
            "/oauth2/authorize?response_type=code&scope=${scope.replace(" ", "%20")}&client_id=$CLIENT_ID&redirect_uri=$CALLBACK"
        )
        return exchange(codeFrom(authorized)).json()["access_token"].asString()
    }

    private fun exchange(code: String) =
        form("/oauth2/token", "grant_type" to "authorization_code", "code" to code, "redirect_uri" to CALLBACK)

    private fun refresh(tokens: JsonNode) =
        form("/oauth2/token", "grant_type" to "refresh_token", "refresh_token" to tokens["refresh_token"].asString())

    private fun groupsOf(tokens: JsonNode): List<String> =
        json.readTree(Base64.getUrlDecoder().decode(tokens["access_token"].asString().split(".")[1]))["groups"]
            .values().map { it.asString() }

    private fun page(path: String) = browser.ask(request(path).header("Accept", "text/html"))

    private fun browserForm(path: String, vararg form: Pair<String, String>) =
        browser.ask(request(path).header("Accept", "text/html").form(form))

    private fun api(method: String, path: String, body: String) = browser.ask(
        request(path).header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body))
    )

    private fun form(path: String, vararg form: Pair<String, String>) = app.ask(
        request(path).header("Origin", APP_ORIGIN).form(form).header(
            "Authorization", "Basic " + Base64.getEncoder().encodeToString("$CLIENT_ID:$CLIENT_SECRET".toByteArray())
        )
    )

    private fun bearer(method: String, path: String, token: String, body: String = "") = app.ask(
        request(path).header("Origin", APP_ORIGIN).header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body))
    )

    private fun request(path: String) = HttpRequest.newBuilder(URI("$address$path"))

    private fun HttpRequest.Builder.form(form: Array<out Pair<String, String>>) =
        header("Content-Type", "application/x-www-form-urlencoded").POST(
            BodyPublishers.ofString(
                form.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, Charsets.UTF_8)}" }
            )
        )

    private fun HttpClient.ask(request: HttpRequest.Builder): Answer {
        val response: HttpResponse<String> = send(request.build(), BodyHandlers.ofString())
        fun header(name: String) = response.headers().firstValue(name).orElse(null)
        return Answer(
            response.statusCode(), header("Location"), response.body(), header("Access-Control-Allow-Origin"),
            header("Content-Type")
        )
    }

    private fun Answer.json(): JsonNode = json.readTree(body)
}
