package com.vauthenticator.identity

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.emailverification.VerifyEMail
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.CheckPassword
import com.vauthenticator.identity.password.domain.PasswordCheck
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.RefusalReason
import com.vauthenticator.identity.password.domain.changepassword.ChangePassword
import com.vauthenticator.identity.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.identity.password.domain.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.identity.password.domain.lifecycle.EvaluatePasswordLifeCycleRules
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRepository
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RecordingMessagePublisher
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.support.passwordLifeCycleRule
import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.cache.CacheOperation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant

private const val FIRST_PASSWORD = "A_Passw0rd!"
private const val SECOND_PASSWORD = "An0ther_Password!"

/** The life of a password through the beans of the whole server, account cache and password history on. */
// -1: no management server, these tests call beans and must not need port 8081
@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "identity.cache.account.enabled=true",
        "identity.cache.account.name=identity_account_cache_flows_test"
    ]
)
@Import(RecordingMessagePublisher::class)
class AccountPasswordFlowsTest {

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
    lateinit var verifyEMail: VerifyEMail

    @Autowired
    lateinit var resetPassword: ResetPassword

    @Autowired
    lateinit var changePassword: ChangePassword

    @Autowired
    lateinit var completeMandatoryPasswordChange: CompleteMandatoryPasswordChange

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
    lateinit var passwordHasher: PasswordHasher

    @Autowired
    lateinit var ticketRepository: TicketRepository

    @Autowired
    lateinit var consecutiveFailedLogins: ConsecutiveFailedLogins

    @Autowired
    @Qualifier("accountCacheOperation")
    lateinit var accountCache: CacheOperation<String, String>

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        JdbcUtils.jdbcClient.sql("INSERT INTO ROLE (name) VALUES ('ROLE_USER'), ('$VAUTHENTICATOR_ADMIN')").update()
        accountCache.evictAll()
        consecutiveFailedLogins.reset(EMAIL)
    }

    private fun signUpWith(password: String) = signUp.execute(
        A_CLIENT_APP_ID,
        NewAccount(EMAIL, password, "A First Name", "A Last Name", null, null, null)
    )

    private fun check(password: String) = checkPassword.execute(EMAIL, password, A_CLIENT_APP_ID)

    // also leaves the account in the cache, so the next write has something to evict
    private fun cachedAccount() = accountRepository.accountFor(EMAIL)!!

    private fun provenWith(password: String, mandatoryAction: AccountMandatoryAction) {
        val proven = check(password) as PasswordCheck.Proven
        assertThat(proven.account.mandatoryAction).isEqualTo(mandatoryAction)
    }

    private fun emailVerificationTicket() =
        JdbcUtils.jdbcClient.sql("SELECT ticket FROM TICKET WHERE purpose = 'EMAIL_VERIFICATION'")
            .query(String::class.java)
            .single()

    @Test
    fun `an email that has an account is refused as already registered, whatever the password`() {
        signUpWith(FIRST_PASSWORD)

        assertThrows(AccountRegistrationException::class.java) { signUpWith(FIRST_PASSWORD) }
    }

    @Test
    fun `from the signup to a forced password change`() {
        signUpWith(FIRST_PASSWORD)
        assertThat(cachedAccount().accountNonLocked).isFalse()
        assertThat(check(FIRST_PASSWORD)).isEqualTo(PasswordCheck.Refused(RefusalReason.LOCKED))

        verifyEMail.execute(emailVerificationTicket())
        assertThat(cachedAccount().enabled).isTrue()
        provenWith(FIRST_PASSWORD, AccountMandatoryAction.NO_ACTION)

        passwordLifeCycleRepository.store(passwordLifeCycleRule)
        evaluatePasswordLifeCycleRules.execute()
        assertThat(cachedAccount().mandatoryAction).isEqualTo(AccountMandatoryAction.RESET_PASSWORD)
        provenWith(FIRST_PASSWORD, AccountMandatoryAction.RESET_PASSWORD)

        completeMandatoryPasswordChange.execute(EMAIL, SECOND_PASSWORD)
        assertThat(cachedAccount().mandatoryAction).isEqualTo(AccountMandatoryAction.NO_ACTION)
        provenWith(SECOND_PASSWORD, AccountMandatoryAction.NO_ACTION)
    }

    // no caller is authenticated here: an account holder's own flows ask for no Administrator
    private fun anAdministratorAccount(state: Account = anAccount().copy(accountNonLocked = true)) {
        accountRepository.create(state.copy(authorities = setOf(VAUTHENTICATOR_ADMIN)), A_PASSWORD_HASH)
    }

    private fun aTicket(purpose: TicketPurpose): String {
        ticketRepository.store(
            Ticket(TicketId("A_TICKET"), EMAIL, A_CLIENT_APP_ID, Instant.now().plusSeconds(60), purpose)
        )
        return "A_TICKET"
    }

    private fun passwordIs(password: String) =
        assertThat(passwordHasher.matches(password, accountPasswords.hashOf(EMAIL)!!)).isTrue()

    @Test
    fun `an administrator account verifies its email`() {
        anAdministratorAccount(anAccount().copy(accountNonLocked = false, enabled = false, emailVerified = false))

        verifyEMail.execute(aTicket(TicketPurpose.EMAIL_VERIFICATION))

        assertThat(cachedAccount().emailVerified).isTrue()
    }

    @Test
    fun `an administrator account resets its password`() {
        anAdministratorAccount()

        resetPassword.execute(aTicket(TicketPurpose.RESET_PASSWORD), SECOND_PASSWORD)

        passwordIs(SECOND_PASSWORD)
    }

    @Test
    fun `an administrator account changes its password`() {
        anAdministratorAccount()

        changePassword.execute(EMAIL, SECOND_PASSWORD)

        passwordIs(SECOND_PASSWORD)
    }

    @Test
    fun `an administrator account completes a forced password change`() {
        anAdministratorAccount(
            anAccount().copy(accountNonLocked = true, mandatoryAction = AccountMandatoryAction.RESET_PASSWORD)
        )

        completeMandatoryPasswordChange.execute(EMAIL, SECOND_PASSWORD)

        passwordIs(SECOND_PASSWORD)
        assertThat(cachedAccount().mandatoryAction).isEqualTo(AccountMandatoryAction.NO_ACTION)
    }
}
