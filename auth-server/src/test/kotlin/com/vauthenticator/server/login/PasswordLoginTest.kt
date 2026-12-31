package com.vauthenticator.server.login

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.events.FailedLoginLockAppliedEvent
import com.vauthenticator.server.events.FailedLoginLockReleasedEvent
import com.vauthenticator.server.events.VAuthenticatorAuthEvent
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.role.domain.Role
import com.vauthenticator.server.role.domain.RoleRepository
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JdbcUtils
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
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.MediaType.TEXT_HTML
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.FactorGrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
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
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.*
import java.util.concurrent.CopyOnWriteArrayList

private const val PASSWORD = "the-account-password"
private const val WRONG_PASSWORD = "not-the-account-password"
private const val CLIENT_ID = "a-client-app"
private const val CLIENT_SECRET = "a-client-secret"
private const val CALLBACK = "http://a-client-app/callback"
private const val FAILURES_KEY = "consecutive_failed_logins_$EMAIL"

/** The login form on the whole server: what a password login counts, publishes, stores and puts in the tokens. */
class PasswordLoginTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext
        private lateinit var mvc: MockMvc
        private lateinit var account: Account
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
                "--spring.kafka.bootstrap-servers=127.0.0.1:1"
            )
            server.addApplicationListener(ApplicationListener<PayloadApplicationEvent<*>> { event ->
                (event.payload as? VAuthenticatorEvent)?.let(events::add)
            })
            mvc = MockMvcBuilders.webAppContextSetup(server as WebApplicationContext)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()

            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(KeySetUpJob::class.java).execute()
            server.getBean(RoleRepository::class.java).save(Role("A_ROLE", "a role"))
            JdbcUtils.jdbcClient.sql("INSERT INTO GROUPS (name, description) VALUES ('A_GROUP', 'a group')").update()
            account = anAccount().copy(
                password = encoder.encode(PASSWORD), emailVerified = true,
                accountNonExpired = true, accountNonLocked = true, credentialsNonExpired = true,
                authorities = setOf("A_ROLE"), groups = setOf("A_GROUP"),
                birthDate = Date.isoDateFor("1990-12-11"), phone = Phone.phoneFor("+39 333 1234567"),
                locale = UserLocale.localeFrom("it-IT")
            )
            accounts().create(account)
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
        fun stopServer() = server.close()

        private fun accounts() = server.getBean(AccountRepository::class.java)
    }

    private val redis = server.getBean(StringRedisTemplate::class.java)
    private val session = MockHttpSession()
    private val json = ObjectMapper()

    @BeforeEach
    fun setUp() {
        accounts().save(account)
        redis.delete(FAILURES_KEY)
        events.clear()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `a wrong password counts once`(output: CapturedOutput) {
        logIn(WRONG_PASSWORD, expected = "/login?error")

        assertThat(redis.opsForValue().get(FAILURES_KEY)).isEqualTo("1")
        assertThat(loginEvents()).containsExactly("AuthenticationFailureBadCredentialsEvent")
        assertThat(events.single().principal).isEqualTo(EMAIL)
        assertThat(output.out).contains("Account found for $EMAIL username")
    }

    @Test
    fun `an unknown username is refused as a wrong password, and counts for nothing`() {
        logIn(PASSWORD, username = "nobody@domain.com", expected = "/login?error")

        assertThat(loginEvents()).containsExactly("AuthenticationFailureBadCredentialsEvent")
        assertThat(redis.hasKey("consecutive_failed_logins_nobody@domain.com")).isFalse()
    }

    @Test
    fun `the wrong password that reaches the threshold locks the account, for the client app asking`() {
        authorize()
        repeat(4) { logIn(WRONG_PASSWORD, expected = "/login?error") }
        assertThat(events.filterIsInstance<FailedLoginLockAppliedEvent>()).isEmpty()

        logIn(WRONG_PASSWORD, expected = "/login?error")

        assertThat(loginEvents()).hasSize(5).containsOnly("AuthenticationFailureBadCredentialsEvent")
        val applied = events.filterIsInstance<FailedLoginLockAppliedEvent>().single()
        assertThat(applied.clientId).isEqualTo(CLIENT_ID)
        assertThat(applied.requestContext?.ipAddress).isEqualTo("127.0.0.1")
        assertThat(accounts().accountFor(EMAIL)!!.lockedUntil).isNotNull()

        logIn(PASSWORD, expected = "/login?error")
        assertThat(loginEvents().last()).isEqualTo("AuthenticationFailureLockedEvent")
        assertThat(redis.hasKey(FAILURES_KEY)).isFalse()
    }

    @Test
    fun `an expired lock is lifted at the next login`() {
        accounts().save(account.lockUntil(Instant.now().minusSeconds(1).truncatedTo(ChronoUnit.MICROS)))

        logIn(PASSWORD, expected = "/")

        assertThat(events.filterIsInstance<FailedLoginLockReleasedEvent>().single().clientId).isEmpty()
        assertThat(loginEvents()).contains("AuthenticationSuccessEvent")
        assertThat(accounts().accountFor(EMAIL)!!.accountNonLocked).isTrue()
    }

    @Test
    fun `the state of the account refuses the login, and counts for nothing`() {
        mapOf(
            account.lock() to "AuthenticationFailureLockedEvent",
            account.copy(enabled = false) to "AuthenticationFailureDisabledEvent",
            account.copy(accountNonExpired = false) to "AuthenticationFailureExpiredEvent",
            account.copy(credentialsNonExpired = false) to "AuthenticationFailureCredentialsExpiredEvent"
        ).forEach { (refused, event) ->
            events.clear()
            accounts().save(refused)

            logIn(PASSWORD, expected = "/login?error")

            assertThat(loginEvents()).containsExactly(event)
        }

        // the lock is told before the password
        events.clear()
        accounts().save(account.lock())
        logIn(WRONG_PASSWORD, expected = "/login?error")
        assertThat(loginEvents()).containsExactly("AuthenticationFailureLockedEvent")
        assertThat(redis.hasKey(FAILURES_KEY)).isFalse()
    }

    @Test
    fun `the right password resets the count`() {
        logIn(WRONG_PASSWORD, expected = "/login?error")

        logIn(PASSWORD, expected = "/")

        assertThat(redis.hasKey(FAILURES_KEY)).isFalse()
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

        accounts().save(account.lock())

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
