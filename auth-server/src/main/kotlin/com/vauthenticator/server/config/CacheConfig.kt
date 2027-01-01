package com.vauthenticator.server.config

import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.cache.RedisCacheOperation
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.RedisTemplate
import java.time.Duration

/**
 * The opt-in Redis cache region of the client apps. Every write below the cached repository must evict from it
 * (ADR-0012).
 */
@Configuration(proxyBeanMethods = false)
class CacheConfig {

    @Bean
    @ConditionalOnProperty(name = ["vauthenticator.cache.client-application.enabled"], havingValue = "true")
    fun clientApplicationCacheOperation(
        redisTemplate: RedisTemplate<*, *>,
        @Value("\${vauthenticator.cache.client-application.ttl}") ttl: Duration,
        @Value("\${vauthenticator.cache.client-application.name}") cacheRegionName: String,
    ): CacheOperation<String, String> = RedisCacheOperation(
        cacheName = cacheRegionName,
        ttl = ttl,
        redisTemplate = redisTemplate as RedisTemplate<String, String>
    )
}
