package com.vauthenticator.identity.account.adapter

import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.RedisUtils.aRedisTemplate
import com.vauthenticator.platform.cache.RedisCacheOperation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.time.Duration
import java.time.Instant

private val LOCKED_UNTIL: Instant = Instant.parse("2026-10-25T10:16:30Z")

class CachedJdbcAccountRepositoryTest {

    private val accountCache =
        RedisCacheOperation<String, String>("identity_account_cache_test", Duration.ofMinutes(1), aRedisTemplate())
    private val jdbcAccountRepository = JdbcAccountRepository(jdbcClient, transactions)
    private val uut = CachedAccountRepository(
        AccountCacheContentConverter(ObjectMapper()),
        accountCache,
        jdbcAccountRepository
    )
    private val account = anAccount().copy(accountNonExpired = true, credentialsNonExpired = true)

    @BeforeEach
    fun setUp() {
        resetDb()
        accountCache.evictAll()
    }

    @Test
    fun `when a locked account is read from the cache it is still locked`() {
        uut.create(account.lock(), A_PASSWORD_HASH)
        uut.accountFor(account.username)

        assertEquals(account.lock(), uut.accountFor(account.username))
    }

    @Test
    fun `when an account under a failed-login lock is read from the cache it keeps the lock end`() {
        uut.create(account.lockUntil(LOCKED_UNTIL), A_PASSWORD_HASH)
        uut.accountFor(account.username)

        assertEquals(account.lockUntil(LOCKED_UNTIL), uut.accountFor(account.username))
    }

    // the read happens inside the update, before the eviction
    @Test
    fun `when an account is read while it is being updated the updated account is read afterwards`() {
        lateinit var cachedAccountRepository: AccountRepository
        val readWhileUpdating = object : AccountRepository by jdbcAccountRepository {
            override fun update(username: String, change: (Account) -> Account): Account? =
                jdbcAccountRepository.update(username) {
                    cachedAccountRepository.accountFor(username)
                    change(it)
                }
        }
        cachedAccountRepository =
            CachedAccountRepository(AccountCacheContentConverter(ObjectMapper()), accountCache, readWhileUpdating)
        cachedAccountRepository.create(account.unlock(), A_PASSWORD_HASH)

        cachedAccountRepository.update(account.username) { it.lock() }

        assertEquals(account.lock(), cachedAccountRepository.accountFor(account.username))
    }
}
