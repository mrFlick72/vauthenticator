package com.vauthenticator.identity.role.adapter

import com.vauthenticator.platform.cache.CacheContentConverter
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository

private const val ROLES_CACHE_KEY = "roles"

class CachedRoleRepository(
    private val cacheContentConverter: CacheContentConverter<List<Role>>,
    private val cacheOperation: CacheOperation<String, String>,
    private val delegate: RoleRepository
) : RoleRepository by delegate {

    override fun findAll(): List<Role> =
        cacheOperation.get(ROLES_CACHE_KEY)
            ?.let { cacheContentConverter.getObjectFromCacheContentFor(it) }
            ?: delegate.findAll().also { loadedRoles ->
                cacheOperation.put(
                    ROLES_CACHE_KEY,
                    cacheContentConverter.loadableContentIntoCacheFor(loadedRoles)
                )
            }

    override fun save(role: Role) {
        try {
            delegate.save(role)
        } finally {
            cacheOperation.evict(ROLES_CACHE_KEY)
        }
    }

    override fun delete(role: String) {
        try {
            delegate.delete(role)
        } finally {
            cacheOperation.evict(ROLES_CACHE_KEY)
        }
    }
}
