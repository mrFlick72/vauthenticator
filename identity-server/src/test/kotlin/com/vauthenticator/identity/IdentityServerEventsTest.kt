package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.CheckPassword
import com.vauthenticator.identity.password.domain.changepassword.ChangePassword
import com.vauthenticator.identity.password.domain.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.identity.password.domain.lifecycle.EvaluatePasswordLifeCycleRules
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRepository
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.passwordLifeCycleRule
import com.vauthenticator.identity.support.RecordingMessagePublisher
import com.vauthenticator.platform.messaging.domain.MessagePublishingException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

private const val A_PASSWORD = "A_Passw0rd!"

/** What the whole server puts on its events Channel. */
@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "login.failed-login-lock.threshold=2",
        "event.channel=another-channel"
    ]
)
@Import(RecordingMessagePublisher::class)
class IdentityServerEventsTest {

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
    lateinit var changePassword: ChangePassword

    @Autowired
    lateinit var checkPassword: CheckPassword

    @Autowired
    lateinit var evaluatePasswordLifeCycleRules: EvaluatePasswordLifeCycleRules

    @Autowired
    lateinit var passwordLifeCycleRepository: PasswordLifeCycleRepository

    @Autowired
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var accountPasswords: AccountPasswords

    @Autowired
    lateinit var consecutiveFailedLogins: ConsecutiveFailedLogins

    @Autowired
    lateinit var broker: RecordingMessagePublisher

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        JdbcUtils.jdbcClient.sql("INSERT INTO ROLE (name) VALUES ('ROLE_USER')").update()
        consecutiveFailedLogins.reset(EMAIL)
        broker.clear()
    }

    private fun aSignUp() = signUp.execute(
        A_CLIENT_APP_ID,
        NewAccount(EMAIL, A_PASSWORD, "A First Name", "A Last Name", null, null, null)
    )

    @Test
    fun `a sign-up is published before its verification challenge`() {
        aSignUp()

        assertThat(broker.publishedTypes()).containsExactly("AccountSignedUp", "EmailVerificationChallengeIssued")
    }

    @Test
    fun `the events go to the configured Channel`() {
        aSignUp()

        assertThat(broker.channels).isNotEmpty.containsOnly("another-channel")
    }

    @Test
    fun `a sign-up never carries the password`() {
        aSignUp()

        val hash = accountPasswords.hashOf(EMAIL)!!
        assertThat(broker.published).isNotEmpty.allSatisfy { assertThat(it).doesNotContain(A_PASSWORD, hash) }
    }

    @Test
    fun `a refused verification challenge fails the sign-up, already published`() {
        broker.refused = "EmailVerificationChallengeIssued"

        assertThrows(MessagePublishingException::class.java) { aSignUp() }

        assertThat(broker.publishedTypes()).containsExactly("AccountSignedUp")
        assertThat(accountRepository.accountFor(EMAIL)).isNotNull
        val tickets = JdbcUtils.jdbcClient.sql("SELECT count(*) FROM TICKET").query(Int::class.java).single()
        assertThat(tickets).isEqualTo(1)
    }

    @Test
    fun `a password change, a lock and a lifecycle action publish nothing`() {
        accountRepository.create(anAccount().copy(accountNonExpired = true, accountNonLocked = true, credentialsNonExpired = true), A_PASSWORD_HASH)

        changePassword.execute(EMAIL, "An0ther_Password!")
        passwordLifeCycleRepository.store(passwordLifeCycleRule)
        evaluatePasswordLifeCycleRules.execute()
        repeat(2) { checkPassword.execute(EMAIL, "wrong", A_CLIENT_APP_ID) }

        val account = accountRepository.accountFor(EMAIL)!!
        assertThat(account.mandatoryAction).isEqualTo(AccountMandatoryAction.RESET_PASSWORD)
        assertThat(account.accountNonLocked).isFalse()
        assertThat(broker.published).isEmpty()
    }
}
