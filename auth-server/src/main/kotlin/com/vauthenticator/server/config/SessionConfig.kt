package com.vauthenticator.server.config

import com.vauthenticator.server.oidc.sessionmanagement.RedisSessionRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanClassLoaderAware
import org.springframework.boot.session.autoconfigure.SessionTimeout
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer
import org.springframework.data.redis.serializer.RedisSerializer
import org.springframework.data.redis.serializer.SerializationException
import org.springframework.security.core.session.SessionRegistry
import java.time.Clock
import java.time.Duration

private val DEFAULT_SESSION_TIMEOUT = Duration.ofMinutes(30)

/** Sessions are in Redis, through Spring Boot's own configuration: every replica shares them, and they outlive a restart. */
@Configuration(proxyBeanMethods = false)
class SessionConfig : BeanClassLoaderAware {

    private lateinit var classLoader: ClassLoader

    override fun setBeanClassLoader(classLoader: ClassLoader) {
        this.classLoader = classLoader
    }

    /** The name Spring Session looks for. */
    @Bean
    fun springSessionDefaultRedisSerializer(): RedisSerializer<Any> =
        ForgivingSessionSerializer(JdkSerializationRedisSerializer(classLoader))

    @Bean
    fun sessionRegistry(
        redisTemplate: RedisTemplate<String, String>, sessionTimeout: SessionTimeout, clock: Clock
    ): SessionRegistry =
        RedisSessionRegistry(redisTemplate, sessionTimeout.timeout ?: DEFAULT_SESSION_TIMEOUT, clock)
}

/**
 * Drops what it cannot read, such as a login stored by a version with other classes: the account holder logs in again,
 * instead of getting an error on every page until the session ends.
 */
private class ForgivingSessionSerializer(private val serializer: RedisSerializer<Any>) : RedisSerializer<Any> {

    private val logger = LoggerFactory.getLogger(ForgivingSessionSerializer::class.java)

    override fun serialize(value: Any?): ByteArray = serializer.serialize(value)

    override fun deserialize(bytes: ByteArray?): Any? = try {
        serializer.deserialize(bytes)
    } catch (e: SerializationException) {
        logger.warn("a session attribute cannot be read and is dropped: {}", e.message)
        null
    }
}
