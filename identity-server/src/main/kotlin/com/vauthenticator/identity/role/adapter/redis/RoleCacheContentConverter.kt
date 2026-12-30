package com.vauthenticator.identity.role.adapter.redis

import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.platform.cache.CacheContentConverter
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper

class RoleCacheContentConverter(private val objectMapper: ObjectMapper) : CacheContentConverter<List<Role>> {
    override fun getObjectFromCacheContentFor(cacheContent: String): List<Role> =
        objectMapper.readValue(cacheContent, object : TypeReference<List<Role>>() {})

    override fun loadableContentIntoCacheFor(source: List<Role>): String =
        objectMapper.writeValueAsString(source)
}
