package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.emailverification.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.identity.account.domain.emailverification.VerifyEMail
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordChallengeIssuedEvent
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RecordingMessagePublisher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

private const val A_PASSWORD = "A_Passw0rd!"

/** Signup, email verification and password reset through the beans and the API of the whole server. */
@RecordApplicationEvents
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        // the same password again is then a new password
        "password.policy.enable-password-reuse-prevention=false"
    ]
)
@Import(RecordingMessagePublisher::class)
class AccountFlowsTest {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun database(registry: DynamicPropertyRegistry) {
            JdbcUtils.createDatabaseIfMissing()
            registry.add("spring.datasource.url") { JdbcUtils.URL }
            registry.add("spring.datasource.username") { JdbcUtils.USER }
            registry.add("spring.datasource.password") { JdbcUtils.PASSWORD }
        }
    }

    @LocalServerPort
    var apiPort: Int = 0

    @Autowired
    lateinit var signUp: SignUp

    @Autowired
    lateinit var verifyEMail: VerifyEMail

    @Autowired
    lateinit var issueResetPasswordChallenge: IssueResetPasswordChallenge

    @Autowired
    lateinit var resetPassword: ResetPassword

    @Autowired
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var accountPasswords: AccountPasswords

    @Autowired
    lateinit var passwordHasher: PasswordHasher

    @Autowired
    lateinit var passwordHistoryRepository: PasswordHistoryRepository

    @Autowired
    lateinit var events: ApplicationEvents

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        JdbcUtils.jdbcClient.sql("INSERT INTO ROLE (name) VALUES ('ROLE_USER')").update()
    }

    private fun aSignedUpAccount() = signUp.execute(
        A_CLIENT_APP_ID,
        NewAccount(EMAIL, A_PASSWORD, "A First Name", "A Last Name", null, null, null)
    )

    private fun put(path: String, body: String) = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$apiPort$path"))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString()
    ).statusCode()

    private fun <T : Any> published(type: Class<T>) = events.stream(type).toList()

    private fun resetTicket(): String {
        issueResetPasswordChallenge.execute(EMAIL)
        val challenge = published(ResetPasswordChallengeIssuedEvent::class.java).last().payload as ResetPasswordChallenge
        assertThat(challenge.resetPasswordLink).startsWith("https://auth.example.com/reset-password/")
        return challenge.resetPasswordLink.substringAfterLast('/')
    }

    @Test
    fun `a signup is published, then followed by a verification link that enables the account`() {
        aSignedUpAccount()

        assertThat(published(VAuthenticatorEvent::class.java).map { it::class })
            // the recorder hears of the challenge first: the verification consumer publishes it while the signup is
            .containsExactlyInAnyOrder(SignUpEvent::class, EmailVerificationChallengeIssuedEvent::class)
        val ticket = JdbcUtils.jdbcClient.sql("SELECT ticket FROM TICKET WHERE purpose = 'EMAIL_VERIFICATION'")
            .query(String::class.java)
            .single()

        verifyEMail.execute(ticket)

        val account = accountRepository.accountFor(EMAIL)!!
        assertThat(account.enabled && account.accountNonLocked && account.emailVerified).isTrue()
    }

    @Test
    fun `a password is reset with the ticket of the link and no token`() {
        aSignedUpAccount()

        val status = put("/api/reset-password/${resetTicket()}", """{"newPassword":"An0ther_Password!"}""")

        assertThat(status).isEqualTo(204)
        assertThat(passwordHasher.matches("An0ther_Password!", accountPasswords.hashOf(EMAIL)!!)).isTrue()
    }

    // as the authorization server answers it
    @Test
    fun `an unknown ticket is a server error`() {
        assertThat(put("/api/reset-password/unknown", """{"newPassword":"$A_PASSWORD"}""")).isEqualTo(500)
    }

    @Test
    fun `a refused new password is a server error and leaves the link usable`() {
        aSignedUpAccount()
        val path = "/api/reset-password/${resetTicket()}"
        fun reset(password: String) = put(path, """{"newPassword":"$password"}""")

        // more than the 72 bytes bcrypt takes, and a password the policy refuses
        assertThat(reset("a!".repeat(37))).isEqualTo(500)
        assertThat(reset("weak")).isEqualTo(500)

        assertThat(reset("An0ther_Password!")).isEqualTo(204)
    }

    @Test
    fun `every other request without a token is refused`() {
        assertThat(put("/api/reset-password-challenge", """{"email":"$EMAIL"}""")).isEqualTo(401)
        assertThat(put("/api/verify-challenge", """{"email":"$EMAIL"}""")).isEqualTo(401)
        assertThat(put("/api/accounts/password", """{"pwd":"$A_PASSWORD"}""")).isEqualTo(401)
        assertThat(put("/api/reset-password", """{"newPassword":"$A_PASSWORD"}""")).isEqualTo(401)
    }

    // salted hashes: the history takes the same password twice
    @Test
    fun `a password used before is accepted again when reuse is allowed`() {
        aSignedUpAccount()

        resetPassword.execute(resetTicket(), A_PASSWORD)

        val kept = JdbcUtils.jdbcClient.sql("SELECT count(*) FROM PASSWORD_HISTORY").query(Int::class.java).single()
        assertThat(kept).isEqualTo(2)
    }
}
