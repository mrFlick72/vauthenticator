package com.vauthenticator.identity.config

import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.cache.RedisCacheOperation
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration

/**
 * The opt-in Redis cache regions. Every write below a cached repository must evict from its region
 * (`auth-server/docs/adr/0012`).
 */
@Configuration(proxyBeanMethods = false)
class CacheConfig {

    // string keys, which `evictAll` matches by the region's name
    @Bean
    @ConditionalOnProperty(name = ["identity.cache.role.enabled"], havingValue = "true")
    fun roleCacheOperation(
        redisTemplate: StringRedisTemplate,
        @Value("\${identity.cache.role.ttl}") ttl: Duration,
        @Value("\${identity.cache.role.name}") cacheRegionName: String,
    ): CacheOperation<String, String> = RedisCacheOperation(
        cacheName = cacheRegionName,
        ttl = ttl,
        redisTemplate = redisTemplate
    )

    @Bean
    @ConditionalOnProperty(name = ["identity.cache.account.enabled"], havingValue = "true")
    fun accountCacheOperation(
        redisTemplate: StringRedisTemplate,
        @Value("\${identity.cache.account.ttl}") ttl: Duration,
        @Value("\${identity.cache.account.name}") cacheRegionName: String,
    ): CacheOperation<String, String> = RedisCacheOperation(
        cacheName = cacheRegionName,
        ttl = ttl,
        redisTemplate = redisTemplate
    )
}
