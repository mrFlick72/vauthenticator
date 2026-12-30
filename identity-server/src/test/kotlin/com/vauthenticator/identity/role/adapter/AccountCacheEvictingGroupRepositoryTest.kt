package com.vauthenticator.identity.role.adapter

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.role.adapter.jdbc.JdbcGroupRepository
import com.vauthenticator.identity.role.domain.Group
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

class AccountCacheEvictingGroupRepositoryTest {

    private val accountCache =
        RedisCacheOperation<String, String>("identity_account_cache_test", Duration.ofMinutes(1), aRedisTemplate())
    private val accountRepository = CachedAccountRepository(
        AccountCacheContentConverter(ObjectMapper()),
        accountCache,
        JdbcAccountRepository(jdbcClient, transactions)
    )
    private val uut =
        AccountCacheEvictingGroupRepository(JdbcGroupRepository(jdbcClient, transactions), accountCache)
    private val group = Group("A_GROUP", "A_GROUP")
    private val account = anAccount().copy(groups = setOf(group.name))

    @BeforeEach
    fun setUp() {
        resetDb()
        accountCache.evictAll()
    }

    @Test
    fun `when a group is deleted a cached account that was in it is no longer in it`() {
        uut.save(group)
        accountRepository.create(account, A_PASSWORD_HASH)
        accountRepository.accountFor(account.username)

        uut.delete(group.name)

        assertEquals(emptySet<String>(), accountRepository.accountFor(account.username)?.groups)
    }
}
