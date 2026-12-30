package com.vauthenticator.identity.account.adapter

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.platform.cache.CacheContentConverter
import com.vauthenticator.platform.cache.CacheOperation
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
internal class CachedAccountRepositoryTest {

    @MockK
    lateinit var delegate: AccountRepository

    @MockK
    lateinit var cacheOperation: CacheOperation<String, String>

    @MockK
    lateinit var accountCacheContentConverter: CacheContentConverter<Account>

    lateinit var underTest: AccountRepository

    @BeforeEach
    fun setUp() {
        underTest = CachedAccountRepository(accountCacheContentConverter, cacheOperation, delegate)
    }


    @Test
    internal fun `when an account is not found into the cache then it is loaded from database and loaded into the cache`() {
        val account = anAccount()
        val username = account.username

        every { cacheOperation.get(username) } returns null
        every { delegate.accountFor(username) } returns account
        every { accountCacheContentConverter.loadableContentIntoCacheFor(account) } returns "account"
        every { cacheOperation.put(username, "account") } just runs

        underTest.accountFor(username)

        verify { cacheOperation.get(username) }
        verify { delegate.accountFor(username) }
        verify { accountCacheContentConverter.loadableContentIntoCacheFor(account) }
        verify { cacheOperation.put(username, "account") }
    }

    @Test
    internal fun `when an account is found from the cache `() {
        val account = anAccount()
        val username = account.username

        every { accountCacheContentConverter.getObjectFromCacheContentFor("account") } returns account
        every { cacheOperation.get(username) } returns "account"

        underTest.accountFor(username)

        verify { cacheOperation.get(username) }
        verify(exactly = 0) { delegate.accountFor(username) }
        verify { accountCacheContentConverter.getObjectFromCacheContentFor("account") }
        verify(exactly = 0) { cacheOperation.put(username, "account") }
    }


    // the cache is keyed by username
    @Test
    fun `when an account is updated the entry read by its username is evicted after the write`() {
        val account = anAccount().copy(username = "a-username")
        val change = { stored: Account -> stored }
        every { cacheOperation.evict(account.username) } just runs
        every { delegate.update(account.username, change) } returns account

        assertEquals(account, underTest.update(account.username, change))

        verifyOrder {
            delegate.update(account.username, change)
            cacheOperation.evict(account.username)
        }
    }

    @Test
    fun `an update that finds no account evicts the entry`() {
        every { cacheOperation.evict(EMAIL) } just runs
        every { delegate.update(EMAIL, any()) } returns null

        assertNull(underTest.update(EMAIL) { it })

        verify { cacheOperation.evict(EMAIL) }
    }

    @Test
    fun `a failed update evicts the entry`() {
        every { cacheOperation.evict(EMAIL) } just runs
        every { delegate.update(EMAIL, any()) } throws IllegalStateException("failed")

        assertThrows(IllegalStateException::class.java) { underTest.update(EMAIL) { it } }

        verify { cacheOperation.evict(EMAIL) }
    }
}
