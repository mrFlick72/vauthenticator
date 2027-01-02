package com.vauthenticator.server.role.adapter.cache

import com.vauthenticator.platform.cache.CacheContentConverter
import com.vauthenticator.server.role.domain.Role
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper

class RoleCacheContentConverter(private val objectMapper: ObjectMapper) : CacheContentConverter<List<Role>> {
    override fun getObjectFromCacheContentFor(cacheContent: String): List<Role> {
        return objectMapper.readValue(cacheContent, object : TypeReference<List<Role>>() {})
    }


    override fun loadableContentIntoCacheFor(source: List<Role>): String =
        objectMapper.writeValueAsString(source)

}
