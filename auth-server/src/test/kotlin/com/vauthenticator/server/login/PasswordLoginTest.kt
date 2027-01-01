package com.vauthenticator.server.login

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.events.VAuthenticatorAuthEvent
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
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.PayloadApplicationEvent
import org.springframework.http.MediaType.TEXT_HTML
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.authentication.event.AuthenticationFailureProviderNotFoundEvent
import org.springframework.security.core.authority.FactorGrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.util.UriComponentsBuilder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList

private const val PASSWORD = "the-account-password"
private const val WRONG_PASSWORD = "not-the-account-password"
private const val CLIENT_ID = "a-client-app"
private const val CLIENT_SECRET = "a-client-secret"
private const val CALLBACK = "http://a-client-app/callback"

/**
 * The login form on the whole server: what a password login counts, publishes, stores and puts in the tokens, and what
 * the refused OAuth2 requests around it publish.
 */
class PasswordLoginTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext
        private lateinit var mvc: MockMvc
        private val account = anAccountHolder().copy(
            emailVerified = true, authorities = setOf("A_ROLE"), groups = setOf("A_GROUP"),
            birthDate = "1990-12-11", phone = "+39 333 1234567", locale = "it-IT"
        )
        private val identityServer = StubIdentityServer()
        private val events = CopyOnWriteArrayList<VAuthenticatorEvent>()

        @JvmStatic
        @BeforeAll
        fun startServer() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
            server = SpringApplicationBuilder(VAuthenticatorApplication::class.java).run(
                "--spring.config.additional-location=file:local/application.yml",
                "--server.port=0",
                "--management.server.port=0",
                "--spring.kafka.bootstrap-servers=127.0.0.1:1",
                "--identity-server.base-url=${identityServer.baseUrl}"
            )
            server.addApplicationListener(ApplicationListener<PayloadApplicationEvent<*>> { event ->
                (event.payload as? VAuthenticatorEvent)?.let(events::add)
            })
            mvc = MockMvcBuilders.webAppContextSetup(server as WebApplicationContext)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()

            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(KeySetUpJob::class.java).execute()
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET))).copy(
                    withPkce = WithPkce.disabled,
                    scopes = Scopes.from(Scope.OPEN_ID, Scope.PROFILE, Scope.EMAIL),
                    authorizedGrantTypes = AuthorizedGrantTypes.from(
                        AuthorizedGrantType.AUTHORIZATION_CODE, AuthorizedGrantType.REFRESH_TOKEN
                    ),
                    webServerRedirectUri = CallbackUri(CALLBACK),
                    accessTokenValidity = TokenTimeToLive(600),
                    refreshTokenValidity = TokenTimeToLive(600)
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

    private val session = MockHttpSession()
    private val json = ObjectMapper()

    @BeforeEach
    fun setUp() {
        identityServer.has(account, PASSWORD)
        identityServer.asked.clear()
        events.clear()
    }

    // what the identity server makes of a check is tested there: CheckPasswordTest (the count, the lock, its release)
    // and InternalApiContractTest (the events of the lock name the client app and the browser sent here)
    @Test
    fun `a wrong password is checked once`() {
        logIn(WRONG_PASSWORD, expected = "/login?error")

        assertCheckedOnce()
        assertThat(loginEvents()).containsExactly("AuthenticationFailureBadCredentialsEvent")
        assertThat(events.single().principal).isEqualTo(EMAIL)
    }

    @Test
    fun `an unknown username is refused as a wrong password`() {
        logIn(PASSWORD, username = "nobody@domain.com", expected = "/login?error")

        assertCheckedOnce()
        assertThat(loginEvents()).containsExactly("AuthenticationFailureBadCredentialsEvent")
    }

    @Test
    fun `a username no account can have is refused`() {
        logIn(PASSWORD, username = "nobody\u0000@domain.com", expected = "/login?error")

        assertThat(identityServer.asked).isEmpty()
        assertThat(loginEvents()).isEmpty()
    }

    @Test
    fun `a check says which client app is asking, and for which browser`() {
        authorize()
        logIn(WRONG_PASSWORD, expected = "/login?error")

        val check = identityServer.asked("password-check").single()
        assertThat(check["clientAppId"].asString()).isEqualTo(CLIENT_ID)
        assertThat(check["context"]["ipAddress"].asString()).isEqualTo("127.0.0.1")
        assertThat(check["context"]["sessionReference"].asString()).isNotBlank().isNotEqualTo(session.id)
    }

    @Test
    fun `the state of the account refuses the login`() {
        mapOf(
            RefusalReason.LOCKED to "AuthenticationFailureLockedEvent",
            RefusalReason.DISABLED to "AuthenticationFailureDisabledEvent",
            RefusalReason.ACCOUNT_EXPIRED to "AuthenticationFailureExpiredEvent",
            RefusalReason.CREDENTIALS_EXPIRED to "AuthenticationFailureCredentialsExpiredEvent"
        ).forEach { (refusal, event) ->
            events.clear()
            identityServer.has(account, PASSWORD, refusal)

            logIn(PASSWORD, expected = "/login?error")

            assertThat(loginEvents()).containsExactly(event)
        }
    }

    @Test
    fun `Spring Boot adds no user of its own`() {
        assertThat(server.getBeansOfType(UserDetailsService::class.java)).isEmpty()
    }

    @Test
    fun `the right password after a wrong one logs in, and is all the identity server is asked`() {
        logIn(WRONG_PASSWORD, expected = "/login?error")
        identityServer.asked.clear()

        logIn(PASSWORD, expected = "/")

        assertCheckedOnce()
        assertThat(loginEvents()).containsExactly(
            "AuthenticationFailureBadCredentialsEvent",
            "AuthenticationSuccessEvent", "SessionFixationProtectionEvent", "InteractiveAuthenticationSuccessEvent"
        )
    }

    @Test
    fun `a login is stored as Spring's own user, without the password`() {
        codeFor(PASSWORD)

        val attributes = JdbcUtils.jdbcClient
            .sql("SELECT attributes FROM oauth2_authorization ORDER BY authorization_code_issued_at DESC LIMIT 1")
            .query { rs, _ -> String(rs.getBytes("attributes")) }.single()

        // servers of the previous version read this too, during a rolling update
        val stored = json.readTree(attributes)["java.security.Principal"]
        assertThat(stored["@class"].asString()).isEqualTo(UsernamePasswordAuthenticationToken::class.java.name)
        assertThat(stored["principal"]).isEqualTo(
            json.readTree(
                """
                {
                  "@class": "org.springframework.security.core.userdetails.User",
                  "username": "$EMAIL",
                  "password": null,
                  "enabled": true,
                  "accountNonExpired": true,
                  "accountNonLocked": true,
                  "credentialsNonExpired": true,
                  "authorities": [
                    "java.util.Collections${'$'}UnmodifiableSet",
                    [{"@class": "org.springframework.security.core.authority.SimpleGrantedAuthority", "authority": "A_ROLE"}]
                  ]
                }
                """
            )
        )
        assertThat(stored["credentials"].isNull).isTrue()
        assertThat(stored["details"]["remoteAddress"].asString()).isEqualTo("127.0.0.1")
        assertThat(stored["authorities"][1].values().map { it["@class"].asString() to it["authority"].asString() }).containsExactly(
            SimpleGrantedAuthority::class.java.name to "A_ROLE",
            FactorGrantedAuthority::class.java.name to "FACTOR_PASSWORD"
        )
    }

    @Test
    fun `the tokens carry roles and groups, also after a refresh, and a lock does not stop them`() {
        val tokens = tokens(
            "grant_type" to "authorization_code", "code" to codeFor(PASSWORD), "redirect_uri" to CALLBACK
        )
        assertCarriesRolesAndGroups(tokens["access_token"])
        assertCarriesRolesAndGroups(tokens["id_token"])

        identityServer.has(account.copy(accountNonLocked = false), PASSWORD)

        val refreshed = tokens("grant_type" to "refresh_token", "refresh_token" to tokens["refresh_token"].asString())
        assertCarriesRolesAndGroups(refreshed["access_token"])

        val userInfo = mvc.perform(
            get("/userinfo").header("Authorization", "Bearer ${refreshed["access_token"].asString()}")
        ).andReturn().response
        assertThat(userInfo.status).isEqualTo(200)
        val claims = json.readTree(userInfo.contentAsString)
        assertThat(claims["updated_at"].isNumber).isTrue()
        assertThat((claims as ObjectNode).without("updated_at")).isEqualTo(
            json.readTree(
                """
                {
                  "sub": "$EMAIL",
                  "email": "$EMAIL",
                  "email_verified": true,
                  "authorities": ["A_ROLE"],
                  "name": "A First Name A Last Name",
                  "given_name": "A First Name",
                  "family_name": "A Last Name",
                  "middle_name": "",
                  "phone_number": "+39 333 1234567",
                  "phone_number_verified": true,
                  "birthdate": "1990-12-11",
                  "locale": "it-IT"
                }
                """
            )
        )
    }

    @Test
    fun `a refused token request is published once, with its client app`() {
        assertThat(token(CLIENT_SECRET, "grant_type" to "authorization_code", "code" to "unknown", "redirect_uri" to CALLBACK))
            .isEqualTo(400)
        assertRefusedOnce(principal = CLIENT_ID)

        events.clear()
        assertThat(token("not-the-secret", "grant_type" to "refresh_token", "refresh_token" to "unknown")).isEqualTo(401)
        assertRefusedOnce(principal = CLIENT_ID)

        // the client app is proven here, then its request is refused
        events.clear()
        assertThat(token(CLIENT_SECRET, "grant_type" to "refresh_token", "refresh_token" to "unknown")).isEqualTo(400)
        assertThat(loginEvents()).containsExactly(
            "AuthenticationSuccessEvent", "AuthenticationFailureProviderNotFoundEvent"
        )
    }

    @Test
    fun `a refused consent and a refused logout are published once, with their client app`() {
        logIn(PASSWORD, expected = "/")

        events.clear()
        val consent = mvc.perform(
            post("/oauth2/authorize").session(session).with(csrf()).param("client_id", CLIENT_ID).param("state", "unknown")
        ).andReturn().response
        assertThat(consent.status).isEqualTo(400)
        assertRefusedOnce(principal = EMAIL)

        events.clear()
        val logout = mvc.perform(
            get("/connect/logout").session(session).queryParam("client_id", CLIENT_ID).queryParam("id_token_hint", "unknown")
        ).andReturn().response
        assertThat(logout.status).isEqualTo(400)
        assertRefusedOnce(principal = EMAIL)
    }

    @Test
    fun `an authorization request refused before any authentication is not published`() {
        val refused = mvc.perform(
            get("/oauth2/authorize").session(session).accept(TEXT_HTML)
                .queryParam("response_type", "code").queryParam("scope", "openid")
                .queryParam("client_id", CLIENT_ID).queryParam("redirect_uri", "http://another-app/callback")
        ).andReturn().response

        assertThat(refused.status).isEqualTo(400)
        assertThat(events).isEmpty()
    }

    private fun assertCheckedOnce() =
        assertThat(identityServer.asked.map { it.operation }).containsExactly("password-check")

    private fun assertRefusedOnce(principal: String) {
        val refused = events.single() as VAuthenticatorAuthEvent
        assertThat(refused.payload).isInstanceOf(AuthenticationFailureProviderNotFoundEvent::class.java)
        assertThat(refused.clientId).isEqualTo(CLIENT_ID)
        assertThat(refused.principal).isEqualTo(principal)
    }

    private fun token(secret: String, vararg form: Pair<String, String>): Int {
        val request = post("/oauth2/token").with(httpBasic(CLIENT_ID, secret)).param("client_id", CLIENT_ID)
        form.forEach { (name, value) -> request.param(name, value) }
        return mvc.perform(request).andReturn().response.status
    }

    private fun assertCarriesRolesAndGroups(token: JsonNode) {
        val claims = json.readTree(Base64.getUrlDecoder().decode(token.asString().split(".")[1]))
        assertThat(claims["authorities"].values().map { it.asString() }).containsExactly("A_ROLE", "FACTOR_PASSWORD")
        assertThat(claims["groups"].values().map { it.asString() }).containsExactly("A_GROUP")
    }

    private fun codeFor(password: String): String {
        authorize()
        logIn(password, expected = "/oauth2/authorize")
        return UriComponentsBuilder.fromUriString(authorize()!!).build().queryParams.getFirst("code")!!
    }

    private fun authorize(): String? = mvc.perform(
        get("/oauth2/authorize").session(session).accept(TEXT_HTML)
            .queryParam("response_type", "code").queryParam("scope", "openid profile email")
            .queryParam("client_id", CLIENT_ID).queryParam("redirect_uri", CALLBACK)
    ).andReturn().response.redirectedUrl

    private fun logIn(password: String, username: String = EMAIL, expected: String) {
        val redirect = mvc.perform(
            post("/login").session(session).with(csrf()).param("username", username).param("password", password)
        ).andReturn().response.redirectedUrl
        assertThat(redirect).contains(expected)
    }

    private fun tokens(vararg form: Pair<String, String>): JsonNode {
        val request = post("/oauth2/token").with(httpBasic(CLIENT_ID, CLIENT_SECRET))
        form.forEach { (name, value) -> request.param(name, value) }
        return json.readTree(mvc.perform(request).andReturn().response.contentAsString)
    }

    private fun loginEvents() =
        events.filterIsInstance<VAuthenticatorAuthEvent>().map { it.payload.javaClass.simpleName }
}
