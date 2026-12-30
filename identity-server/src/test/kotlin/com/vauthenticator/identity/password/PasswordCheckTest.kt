package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.CheckPassword
import com.vauthenticator.identity.password.domain.PasswordCheck
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.RefusalReason
import com.vauthenticator.identity.password.domain.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.platform.cache.CacheOperation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant

private const val A_PASSWORD = "A_Passw0rd!"
private const val A_BCRYPT_HASH = "\$2a\$12\$x5Cj0yPX.5uzWLTLs7/u3en2EjBL1SxAKnSUvnUOqPL.4iuTjr.fO"

private val AN_EXPIRED_LOCK_END: Instant = Instant.parse("2026-10-25T10:16:30Z")

/** The Password Check through the beans of the whole server, with an account cache that is behind the database. */
// -1: no management server, these tests call beans and must not need port 8081
@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "identity.cache.account.enabled=true",
        "identity.cache.account.name=identity_account_cache_check_test",
        "login.failed-login-lock.threshold=2",
        "login.failed-login-lock.duration=10m"
    ]
)
class PasswordCheckTest {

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
    lateinit var accountRepository: AccountRepository

    @Autowired
    lateinit var checkPassword: CheckPassword

    @Autowired
    lateinit var passwordHasher: PasswordHasher

    @Autowired
    lateinit var consecutiveFailedLogins: ConsecutiveFailedLogins

    @Autowired
    @Qualifier("accountCacheOperation")
    lateinit var accountCache: CacheOperation<String, String>

    private val account = anAccount().copy(accountNonExpired = true, accountNonLocked = true, credentialsNonExpired = true)

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        JdbcUtils.initRoleTestsInDB()
        accountCache.evictAll()
        consecutiveFailedLogins.reset(EMAIL)
    }

    private fun aCached(account: Account) {
        accountRepository.create(account, A_BCRYPT_HASH)
        accountRepository.accountFor(EMAIL)
    }

    // below the repositories, so nothing evicts the cached account
    private fun inTheDatabase(statement: String) {
        JdbcUtils.jdbcClient.sql(statement).update()
    }

    private fun check(password: String) = checkPassword.execute(EMAIL, password, A_CLIENT_APP_ID)

    @Test
    fun `a lock written below the cache counts at once`() {
        aCached(account)
        inTheDatabase("UPDATE ACCOUNT SET account_non_locked = false")
        assertThat(accountRepository).isInstanceOf(CachedAccountRepository::class.java)
        assertThat(accountRepository.accountFor(EMAIL)?.accountNonLocked).isTrue()

        assertThat(check(A_PASSWORD)).isEqualTo(PasswordCheck.Refused(RefusalReason.LOCKED))
    }

    @Test
    fun `an unlock written below the cache counts at once`() {
        aCached(account.lock())
        inTheDatabase("UPDATE ACCOUNT SET account_non_locked = true")
        assertThat(accountRepository.accountFor(EMAIL)?.accountNonLocked).isFalse()

        assertThat(check(A_PASSWORD)).isEqualTo(PasswordCheck.Proven(account))
    }

    @Test
    fun `the proven account has the roles and the password the database holds`() {
        aCached(account)
        inTheDatabase("INSERT INTO ACCOUNT_ROLE (account_username, role_name) VALUES ('$EMAIL', 'a_role')")
        assertThat(accountRepository.accountFor(EMAIL)?.authorities).isEmpty()

        assertThat(check(A_PASSWORD)).isEqualTo(PasswordCheck.Proven(account.copy(authorities = setOf("a_role"))))

        inTheDatabase("UPDATE ACCOUNT SET password = 'another hash'")
        assertThat(check(A_PASSWORD)).isEqualTo(PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS))
    }

    // the Failed-Login Lock reads the account on its own: a cached lock must not stop the count
    @Test
    fun `failures are counted up to a lock that the cached account shows at once`() {
        aCached(account.lock())
        inTheDatabase("UPDATE ACCOUNT SET account_non_locked = true")

        check("a wrong password")
        check("a wrong password")

        assertThat(accountRepository.accountFor(EMAIL)?.lockedUntil).isNotNull()
        assertThat(check(A_PASSWORD)).isEqualTo(PasswordCheck.Refused(RefusalReason.LOCKED))
    }

    @Test
    fun `after an expired Failed-Login Lock the right password is proven`() {
        accountRepository.create(account.lockUntil(AN_EXPIRED_LOCK_END), A_BCRYPT_HASH)

        assertThat(check(A_PASSWORD)).isEqualTo(PasswordCheck.Proven(account))

        assertThat(accountRepository.accountFor(EMAIL)).isEqualTo(account)
    }

    @Test
    fun `after an expired Failed-Login Lock a wrong password is refused and counted anew`() {
        accountRepository.create(account.lockUntil(AN_EXPIRED_LOCK_END), A_BCRYPT_HASH)

        assertThat(check("a wrong password")).isEqualTo(PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS))
        assertThat(accountRepository.accountFor(EMAIL)).isEqualTo(account)

        check("a wrong password")
        assertThat(accountRepository.accountFor(EMAIL)?.lockedUntil).isAfter(Instant.now())
    }

    @Test
    fun `a long wrong password is refused as bad credentials, also for an unknown username`() {
        accountRepository.create(account, A_BCRYPT_HASH)
        val tooLong = "a".repeat(100)

        assertThat(check(tooLong)).isEqualTo(PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS))
        assertThat(checkPassword.execute("unknown@domain.com", tooLong, A_CLIENT_APP_ID))
            .isEqualTo(PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS))
    }

    // bcrypt reads 72 bytes of a password: what follows them does not count against a stored one
    @Test
    fun `a stored password of 72 bytes is proven with a suffix after it`() {
        val stored = "a!".repeat(36)
        accountRepository.create(account, passwordHasher.hash(stored))

        assertThat(check(stored + "a suffix")).isEqualTo(PasswordCheck.Proven(account))
    }
}
