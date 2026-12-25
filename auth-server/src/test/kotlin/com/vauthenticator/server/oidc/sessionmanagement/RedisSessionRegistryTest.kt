package com.vauthenticator.server.oidc.sessionmanagement

import com.vauthenticator.server.support.RedisUtils.aRedisTemplate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.security.core.userdetails.User
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

private const val USERNAME = "someone@domain.com"

class RedisSessionRegistryTest {
    private val redisTemplate = aRedisTemplate()
    private val start = Instant.parse("2026-12-24T10:00:00Z")
    private val user = User(USERNAME, "", emptyList())

    @BeforeEach
    fun setUp() {
        redisTemplate.connectionFactory!!.connection.use { it.serverCommands().flushDb() }
    }

    @Test
    fun `a session registered on a server is known to another, to its user only`() {
        registryAt(start).registerNewSession("a-session", user)

        val session = registryAt(start).getAllSessions(User(USERNAME, "", emptyList()), false).single()
        assertThat(session.sessionId).isEqualTo("a-session")
        assertThat(session.lastRequest).isEqualTo(java.util.Date.from(start))
        assertThat(registryAt(start).getAllSessions(User("another@domain.com", "", emptyList()), false)).isEmpty()
    }

    @Test
    fun `a session older than the session timeout is forgotten`() {
        registryAt(start).registerNewSession("an-old-session", user)
        registryAt(start.plusSeconds(3601)).registerNewSession("a-session", user)

        assertThat(registryAt(start.plusSeconds(3601)).getAllSessions(user, false).map { it.sessionId })
            .containsExactly("a-session")
    }

    @Test
    fun `what it stores expires, and does not name the user`() {
        registryAt(start).registerNewSession("a-session", user)

        val key = redisTemplate.keys("*")!!.single()
        assertThat(key).doesNotContain(USERNAME)
        assertThat(redisTemplate.getExpire(key)).isBetween(3500, 3600)
    }

    private fun registryAt(now: Instant) =
        RedisSessionRegistry(redisTemplate, Duration.ofHours(1), Clock.fixed(now, ZoneOffset.UTC))
}
