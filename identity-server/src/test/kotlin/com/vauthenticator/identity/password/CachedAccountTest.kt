package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.AdminAccountApiRequest
import com.vauthenticator.identity.account.domain.UpdateAccountAsAdmin
import com.vauthenticator.identity.password.adapter.AccountCacheEvictingAccountPasswords
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.A_PASSWORD_HASH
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

private const val A_NEW_HASH = "{bcrypt}a-new-password-hash"

/** Passwords and cached accounts, through the beans of the whole server. */
// -1: no management server, these tests call beans and must not need port 8081
@SpringBootTest(
    properties = [
        "identity.authorization-server.jwk-set-uri=http://127.0.0.1:1/jwks",
        "identity.front-channel-base-url=https://auth.example.com",
        "password.password-life-cycle.cron=-",
        "management.server.port=-1",
        "identity.cache.account.enabled=true",
        "identity.cache.account.name=identity_account_cache_password_test"
    ]
)
class CachedAccountTest {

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
    lateinit var accountPasswords: AccountPasswords

    @Autowired
    lateinit var updateAccountAsAdmin: UpdateAccountAsAdmin

    @Autowired
    @Qualifier("accountCacheOperation")
    lateinit var accountCache: CacheOperation<String, String>

    private val account = anAccount().copy(mandatoryAction = AccountMandatoryAction.RESET_PASSWORD)

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        accountCache.evictAll()
        accountRepository.create(account, A_PASSWORD_HASH)
        accountRepository.accountFor(EMAIL)
    }

    // or a renamed property would leave these tests without a cache, and nobody would notice
    @Test
    fun `the cache is in use`() {
        assertThat(accountRepository).isInstanceOf(CachedAccountRepository::class.java)
        assertThat(accountPasswords).isInstanceOf(AccountCacheEvictingAccountPasswords::class.java)
        assertThat(accountCache.get(EMAIL)).isNotNull()
    }

    @Test
    fun `an admin save of a cached account keeps the password`() {
        accountPasswords.change(EMAIL, A_NEW_HASH)

        updateAccountAsAdmin.execute(AdminAccountApiRequest(email = EMAIL), A_CLIENT_APP_ID)

        assertThat(accountRepository.accountFor(EMAIL)?.mandatoryAction)
            .isEqualTo(AccountMandatoryAction.NO_ACTION)
        assertThat(accountPasswords.hashOf(EMAIL)).isEqualTo(A_NEW_HASH)
    }

    @Test
    fun `a completed mandatory change evicts the cached account`() {
        accountPasswords.completeMandatoryChange(EMAIL, A_NEW_HASH)

        assertThat(accountRepository.accountFor(EMAIL)?.mandatoryAction)
            .isEqualTo(AccountMandatoryAction.NO_ACTION)
    }
}
