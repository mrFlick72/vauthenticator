package com.vauthenticator.identity.password.adapter

import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.platform.cache.CacheOperation
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class AccountCacheEvictingAccountPasswordsTest {

    private val delegate = mockk<AccountPasswords>()
    private val accountCache = mockk<CacheOperation<String, String>> { every { evict(EMAIL) } just runs }
    private val uut = AccountCacheEvictingAccountPasswords(delegate, accountCache)

    @Test
    fun `the cached account is evicted when the write fails`() {
        every { delegate.completeMandatoryChange(EMAIL, "a hash") } throws IllegalStateException()

        assertThrows(IllegalStateException::class.java) { uut.completeMandatoryChange(EMAIL, "a hash") }

        verify { accountCache.evict(EMAIL) }
    }
}
