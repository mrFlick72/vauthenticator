package com.vauthenticator.identity.password.adapter

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.password.adapter.jdbc.JdbcFailedLoginLockRepository
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockRepository
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.RedisUtils.aRedisTemplate
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.cache.RedisCacheOperation
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.time.Duration
import java.time.Instant

private val LOCKED_UNTIL: Instant = Instant.parse("2026-10-25T10:16:30Z")

class AccountCacheEvictingFailedLoginLockRepositoryTest {

    private val accountCache = RedisCacheOperation<String, String>("identity_account_cache_lock_test", Duration.ofMinutes(1), aRedisTemplate())
    private val accountRepository = CachedAccountRepository(
        AccountCacheContentConverter(ObjectMapper()),
        accountCache,
        JdbcAccountRepository(jdbcClient, transactions)
    )
    private val uut = AccountCacheEvictingFailedLoginLockRepository(JdbcFailedLoginLockRepository(jdbcClient), accountCache)
    private val account = anAccount()

    @BeforeEach
    fun setUp() {
        resetDb()
        accountCache.evictAll()
    }

    @Test
    fun `when a cached account gets a failed-login lock it is read locked`() {
        accountRepository.create(account.unlock(), A_PASSWORD_HASH)
        accountRepository.accountFor(account.username)

        uut.lockUntilIfUnlocked(account.username, LOCKED_UNTIL)

        assertEquals(account.lockUntil(LOCKED_UNTIL), accountRepository.accountFor(account.username))
    }

    @Test
    fun `when a cached account has its failed-login lock released it is read unlocked`() {
        accountRepository.create(account.lockUntil(LOCKED_UNTIL), A_PASSWORD_HASH)
        accountRepository.accountFor(account.username)

        uut.releaseIfLockedUntil(account.username, LOCKED_UNTIL)

        assertEquals(account.unlock(), accountRepository.accountFor(account.username))
    }

    // a lost answer of the database does not say the row was not written
    @Test
    fun `the cached account is evicted when the update fails`() {
        val failing = mockk<FailedLoginLockRepository> {
            every { lockUntilIfUnlocked(any(), any()) } throws IllegalStateException("the answer got lost")
            every { releaseIfLockedUntil(any(), any()) } throws IllegalStateException("the answer got lost")
        }
        val cache = mockk<CacheOperation<String, String>>(relaxed = true)
        val uut = AccountCacheEvictingFailedLoginLockRepository(failing, cache)

        assertThrows(IllegalStateException::class.java) { uut.lockUntilIfUnlocked(account.username, LOCKED_UNTIL) }
        assertThrows(IllegalStateException::class.java) { uut.releaseIfLockedUntil(account.username, LOCKED_UNTIL) }

        verify(exactly = 2) { cache.evict(account.username) }
    }
}
