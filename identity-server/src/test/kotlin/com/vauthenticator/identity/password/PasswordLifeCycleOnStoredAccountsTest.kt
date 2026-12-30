package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.RedisUtils.aRedisTemplate
import com.vauthenticator.identity.support.passwordLifeCycleRule
import com.vauthenticator.platform.cache.RedisCacheOperation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration

/** A rule applies to the stored account, also when the cached one is stale. */
class PasswordLifeCycleOnStoredAccountsTest {

    private val accountCache =
        RedisCacheOperation<String, String>("identity_account_cache_test", Duration.ofMinutes(1), aRedisTemplate())
    private val jdbcAccountRepository = JdbcAccountRepository(jdbcClient, transactions)
    private val accountRepository =
        CachedAccountRepository(AccountCacheContentConverter(ObjectMapper()), accountCache, jdbcAccountRepository)
    private val eventsDispatcher = RecordingEventsDispatcher()
    private val config = PasswordLifeCycleConfig()
    private val rules = config.passwordLifeCycleRepository(jdbcClient)
    private val executor = config.passwordLifeCycleExecutor(
        Clock.systemUTC(),
        accountRepository,
        accountAdministrationFor(notAnAdministrator),
        rules,
        eventsDispatcher
    )

    private val account = anAccount().copy(accountNonLocked = true)
    private val dueRule = passwordLifeCycleRule.copy(
        creationDate = passwordLifeCycleRule.creationDate.minusYears(1)
    )

    @BeforeEach
    fun setUp() {
        resetDb()
        accountCache.evictAll()
        accountRepository.create(account, A_PASSWORD_HASH)
        accountRepository.accountFor(EMAIL)
    }

    @Test
    fun `a change made in between is kept`() {
        jdbcClient.sql("UPDATE ACCOUNT SET first_name='ANOTHER_NAME', enabled=false").update()

        executor.execute(dueRule)

        assertEquals(
            account.copy(
                firstName = "ANOTHER_NAME",
                enabled = false,
                mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
            ),
            accountRepository.accountFor(EMAIL)
        )
        assertEquals(1, eventsDispatcher.dispatched.size)
    }

    @Test
    fun `an action already in effect on the stored account is not published`() {
        jdbcClient.sql("UPDATE ACCOUNT SET account_non_locked=false").update()

        executor.execute(dueRule.copy(action = PasswordLifeCycleAction.ACCOUNT_LOCK))

        assertTrue(eventsDispatcher.dispatched.isEmpty())
    }
}
