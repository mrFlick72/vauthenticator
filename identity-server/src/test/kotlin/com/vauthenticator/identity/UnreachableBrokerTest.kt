package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.platform.messaging.domain.MessagePublishingException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

private const val A_PASSWORD = "A_Passw0rd!"

/** The whole server with its real publisher and no broker where it looks for one. */
@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "spring.kafka.bootstrap-servers=127.0.0.1:1",
        "messaging.publish-timeout=1s",
        // the log is where a link or a password could slip
        "event.consumer.enable.logger-event-consumer=true"
    ]
)
@ExtendWith(OutputCaptureExtension::class)
class UnreachableBrokerTest {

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

    @Autowired
    lateinit var signUp: SignUp

    @Autowired
    lateinit var issueEmailVerificationChallenge: IssueEmailVerificationChallenge

    @Autowired
    lateinit var issueResetPasswordChallenge: IssueResetPasswordChallenge

    @Autowired
    lateinit var accountRepository: AccountRepository

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        JdbcUtils.jdbcClient.sql("INSERT INTO ROLE (name) VALUES ('ROLE_USER')").update()
    }

    private fun aSignUp() = signUp.execute(
        A_CLIENT_APP_ID,
        NewAccount(EMAIL, A_PASSWORD, "A First Name", "A Last Name", null, null, null)
    )

    private fun countOf(table: String) =
        JdbcUtils.jdbcClient.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    @Test
    fun `a sign-up fails, its account stored and no verification link issued`(output: CapturedOutput) {
        assertThrows(MessagePublishingException::class.java) { aSignUp() }

        val account = accountRepository.accountFor(EMAIL)!!
        assertThat(account.enabled || account.accountNonLocked || account.emailVerified).isFalse()
        assertThat(countOf("PASSWORD_HISTORY")).isEqualTo(1)
        assertThat(countOf("TICKET")).isZero()
        assertThrows(AccountRegistrationException::class.java) { aSignUp() }
        assertThat(output).contains("identity-server-events") // the capture sees this run's logs
        // the logger wrote the event, so what follows is about a line that is there
        assertThat(output).contains("event payload: SignedUpAccount(*****)")
        assertThat(output).doesNotContain(A_PASSWORD)
    }

    @Test
    fun `an email verification challenge fails, its ticket stored`(output: CapturedOutput) {
        accountRepository.create(anAccount().copy(emailVerified = false), A_PASSWORD_HASH)

        assertThrows(MessagePublishingException::class.java) { issueEmailVerificationChallenge.execute(EMAIL) }

        assertThat(countOf("TICKET")).isEqualTo(1)
        assertThat(output).contains("identity-server-events") // the capture sees this run's logs
        // the logger wrote the event, so what follows is about a line that is there
        assertThat(output).contains("event payload: EmailVerificationChallenge(*****)")
        assertThat(output).doesNotContain("/email-verify/")
    }

    @Test
    fun `a reset password challenge fails, its ticket stored`(output: CapturedOutput) {
        accountRepository.create(anAccount(), A_PASSWORD_HASH)

        assertThrows(MessagePublishingException::class.java) { issueResetPasswordChallenge.execute(EMAIL) }

        assertThat(countOf("TICKET")).isEqualTo(1)
        assertThat(output).contains("identity-server-events") // the capture sees this run's logs
        // the logger wrote the event, so what follows is about a line that is there
        assertThat(output).contains("event payload: ResetPasswordChallenge(*****)")
        assertThat(output).doesNotContain("/reset-password/")
    }
}
