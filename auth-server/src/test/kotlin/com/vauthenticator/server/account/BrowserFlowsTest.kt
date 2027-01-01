package com.vauthenticator.server.account

import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.account.domain.AccountMandatoryAction.NO_ACTION
import com.vauthenticator.server.account.domain.AccountMandatoryAction.RESET_PASSWORD
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.mfa.domain.MfaDeviceAssociationFilter
import com.vauthenticator.server.mfa.domain.MfaMethodsEnrollment
import com.vauthenticator.server.oauth2.clientapp.domain.*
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
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.context.request.RequestContextHolder
import java.net.CookieManager
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

private const val PASSWORD = "the-account-password"
private const val NEW_PASSWORD = "a-new-account-password"
private const val REFUSED_PASSWORD = "nospecialsymbol"
private const val CLIENT_ID = "a-client-app"

/** Signup, reset, email verification and mandatory change on the whole server: what each one answers. */
class BrowserFlowsTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext
        private lateinit var mvc: MockMvc
        private val account = anAccountHolder().copy(emailVerified = true)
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
                "--spring.kafka.bootstrap-servers=127.0.0.1:1",
                "--identity-server.base-url=${identityServer.baseUrl}"
            )
            mvc = MockMvcBuilders.webAppContextSetup(server as WebApplicationContext)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()

            server.getBean(KeySetUpJob::class.java).execute()
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID)).copy(
                    withPkce = WithPkce.disabled,
                    scopes = Scopes.from(Scope.OPEN_ID, Scope.SIGN_UP, Scope.RESET_PASSWORD),
                    authorizedGrantTypes = AuthorizedGrantTypes.from(AuthorizedGrantType.AUTHORIZATION_CODE),
                    webServerRedirectUri = CallbackUri("http://a-client-app/callback")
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

    private val browser = HttpClient.newBuilder().cookieHandler(CookieManager()).build()

    @BeforeEach
    fun setUp() {
        identityServer.has(account, PASSWORD)
        // what this thread asks is not one request
        RequestContextHolder.resetRequestAttributes()
    }

    @Test
    fun `a refused signup answers 500`() {
        askedByTheClientApp()

        assertThat(send("POST", "/api/accounts", signUp("new@domain.com", REFUSED_PASSWORD))).isEqualTo(500)
        assertThat(send("POST", "/api/accounts", signUp(EMAIL, NEW_PASSWORD))).isEqualTo(500)
        assertThat(identityServer.accountFor("new@domain.com")).isNull()
    }

    @Test
    fun `a signup with a value no account can have answers 500, and creates nothing`() {
        askedByTheClientApp()
        val tooLong = "a".repeat(256)
        val nul = "a\\u0000b"

        listOf(
            """"email":"$tooLong"""", """"email":"$nul"""", """"firstName":"$tooLong"""", """"firstName":"$nul"""",
            """"lastName":"$tooLong"""", """"lastName":"$nul"""", """"phone":"+39 333 ${"1".repeat(40)}"""",
            """"phone":"+39 3${"\\u0000"}3 1234567"""", """"locale":"sl-rozaj-biske-1994""""
        ).forEach { field ->
            val newAccount = """{"email":"new@domain.com","password":"$NEW_PASSWORD","firstName":"A","lastName":"B",$field}"""
            assertThat(send("POST", "/api/accounts", newAccount)).describedAs(field.take(20)).isEqualTo(500)
        }
        assertThat(identityServer.accountFor("new@domain.com")).isNull()
    }

    @Test
    fun `a reset password challenge for an email no account can have answers 500`() {
        askedByTheClientApp()

        assertThat(send("PUT", "/api/reset-password-challenge", """{"email":"a\u0000b"}""")).isEqualTo(500)
    }

    @Test
    fun `a reset password challenge for an unknown email answers 204`() {
        askedByTheClientApp()

        assertThat(send("PUT", "/api/reset-password-challenge", """{"email":"nobody@domain.com"}""")).isEqualTo(204)
    }

    @Test
    fun `a refused reset answers 500, and keeps the ticket`() {
        assertThat(send("PUT", "/api/reset-password/NOT_A_TICKET", newPassword(NEW_PASSWORD))).isEqualTo(500)

        val ticket = identityServer.resetTicketFor(EMAIL)
        assertThat(send("PUT", "/api/reset-password/$ticket", newPassword(REFUSED_PASSWORD))).isEqualTo(500)

        assertThat(send("PUT", "/api/reset-password/$ticket", newPassword(NEW_PASSWORD))).isEqualTo(204)
    }

    @Test
    fun `a link that verifies nothing answers 500`() {
        assertThat(send("GET", "/email-verify/NOT_A_TICKET")).isEqualTo(500)
    }

    @Test
    fun `a link verifies the email once, and MFA then finds it among the devices`() {
        val email = "to-verify@domain.com"
        identityServer.has(account.copy(username = email, email = email, emailVerified = false, enabled = false), PASSWORD)
        val ticket = identityServer.verificationTicketFor(email)
        val mfaMethodsEnrollment = server.getBean(MfaMethodsEnrollment::class.java)

        assertThat(mfaMethodsEnrollment.getEnrollmentsFor(email, MfaDeviceAssociationFilter.ALL)).isEmpty()
        assertThat(send("GET", "/email-verify/$ticket")).isEqualTo(200)
        assertThat(send("GET", "/email-verify/$ticket")).isEqualTo(500)

        assertThat(identityServer.accountFor(email)!!.emailVerified).isTrue()
        val device = mfaMethodsEnrollment.getEnrollmentsFor(email).single()
        assertThat(device.mfaChannel).isEqualTo(email)
        assertThat(device.default).isTrue()
    }

    @Test
    fun `a mandatory password change sets the password and clears the action`() {
        identityServer.has(account.copy(mandatoryAction = RESET_PASSWORD), PASSWORD)
        val session = logIn()

        assertThat(changePassword(session, REFUSED_PASSWORD)).isEqualTo("/change-password?error")
        assertThat(identityServer.accountFor(EMAIL)!!.mandatoryAction).isEqualTo(RESET_PASSWORD)
        assertThat(identityServer.passwordOf(EMAIL)).isEqualTo(PASSWORD)

        assertThat(changePassword(session, NEW_PASSWORD)).isEqualTo("/")
        assertThat(identityServer.accountFor(EMAIL)!!.mandatoryAction).isEqualTo(NO_ACTION)
        assertThat(identityServer.passwordOf(EMAIL)).isEqualTo(NEW_PASSWORD)
    }

    @Test
    fun `the change password page works also with no mandatory action`() {
        assertThat(changePassword(logIn(), NEW_PASSWORD)).isEqualTo("/")

        assertThat(identityServer.passwordOf(EMAIL)).isEqualTo(NEW_PASSWORD)
    }

    private fun logIn(): MockHttpSession {
        val session = MockHttpSession()
        mvc.perform(post("/login").session(session).with(csrf()).param("username", EMAIL).param("password", PASSWORD))
        return session
    }

    private fun changePassword(session: MockHttpSession, newPassword: String): String? =
        mvc.perform(post("/change-password").session(session).with(csrf()).param("new-password", newPassword))
            .andReturn().response.redirectedUrl

    // an authorization request nobody is logged in for leaves the client app in the session
    private fun askedByTheClientApp() {
        send(
            "GET", "/oauth2/authorize?response_type=code&client_id=$CLIENT_ID&scope=openid" +
                    "&redirect_uri=http://a-client-app/callback"
        )
    }

    private fun send(method: String, path: String, body: String? = null): Int {
        val port = server.environment.getProperty("local.server.port")
        val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
            .header("Accept", "text/html,application/json")
            .header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .build()
        return browser.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    private fun signUp(email: String, password: String) =
        """{"email":"$email","password":"$password","firstName":"A","lastName":"B"}"""

    private fun newPassword(value: String) = """{"newPassword":"$value"}"""
}
