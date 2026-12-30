package com.vauthenticator.identity.role.adapter

import com.vauthenticator.platform.cache.CacheContentConverter
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.adminRole
import com.vauthenticator.identity.support.defaultRole
import com.vauthenticator.identity.support.roles
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.*

private const val caceh_content = "roles-junit-content"

private const val cache_key = "roles"


@ExtendWith(MockKExtension::class)
class CachedRoleRepositoryTest {

    @MockK
    lateinit var delegate: RoleRepository

    @MockK
    lateinit var cacheOperation: CacheOperation<String, String>

    @MockK
    lateinit var roleCacheContentConverter: CacheContentConverter<List<Role>>

    lateinit var underTest: RoleRepository

    @BeforeEach
    fun setUp() {
        underTest = CachedRoleRepository(roleCacheContentConverter, cacheOperation, delegate)
    }


    @Test
    internal fun `when a role is not found into the cache then it is loaded from database and loaded into the cache`() {
        every { cacheOperation.get(cache_key) } returns null
        every { delegate.findAll() } returns roles
        every { roleCacheContentConverter.loadableContentIntoCacheFor(roles) } returns caceh_content
        every { cacheOperation.put(cache_key, caceh_content) } just runs

        underTest.findAll()

        verify { cacheOperation.get(cache_key) }
        verify { delegate.findAll() }
        verify { roleCacheContentConverter.loadableContentIntoCacheFor(roles) }
        verify { cacheOperation.put(cache_key, caceh_content) }
    }

    @Test
    internal fun `when a role is found from the cache`() {
        every { cacheOperation.get(cache_key) } returns caceh_content
        every { roleCacheContentConverter.getObjectFromCacheContentFor(caceh_content) } returns roles

        underTest.findAll()

        verify { cacheOperation.get(cache_key) }
        verify(exactly = 0) { delegate.findAll() }
        verify { roleCacheContentConverter.getObjectFromCacheContentFor(caceh_content) }
        verify(exactly = 0) { cacheOperation.put(cache_key, caceh_content) }
    }


    @Test
    fun `when a role is updated the cache is evicted after the write`() {
        every { cacheOperation.evict(cache_key) } just runs
        every { delegate.save(defaultRole) } just runs

        underTest.save(defaultRole)

        verifyOrder {
            delegate.save(defaultRole)
            cacheOperation.evict(cache_key)
        }
    }

    @Test
    fun `when a role is deleted the cache is evicted after the write`() {
        every { cacheOperation.evict(cache_key) } just runs
        every { delegate.delete(adminRole.name) } just runs

        underTest.delete(adminRole.name)

        verifyOrder {
            delegate.delete(adminRole.name)
            cacheOperation.evict(cache_key)
        }
    }

    @Test
    fun `a failed update evicts the cache`() {
        every { cacheOperation.evict(cache_key) } just runs
        every { delegate.save(defaultRole) } throws IllegalStateException("failed")

        assertThrows(IllegalStateException::class.java) { underTest.save(defaultRole) }

        verify { cacheOperation.evict(cache_key) }
    }

    @Test
    fun `a failed delete evicts the cache`() {
        every { cacheOperation.evict(cache_key) } just runs
        every { delegate.delete(adminRole.name) } throws IllegalStateException("failed")

        assertThrows(IllegalStateException::class.java) { underTest.delete(adminRole.name) }

        verify { cacheOperation.evict(cache_key) }
    }
}
