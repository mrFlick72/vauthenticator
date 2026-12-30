package com.vauthenticator.identity.role

import com.vauthenticator.identity.config.CacheConfig
import com.vauthenticator.identity.role.adapter.CachedRoleRepository
import com.vauthenticator.identity.role.domain.Group
import com.vauthenticator.identity.role.domain.GroupRepository
import com.vauthenticator.identity.role.adapter.jdbc.JdbcRoleRepository
import com.vauthenticator.identity.role.domain.ProtectedRoleFromDeletionException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RedisUtils.aRedisTemplate
import com.vauthenticator.platform.cache.CacheOperation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.ApplicationContext
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper
import java.util.function.Supplier

private const val CACHE_REGION = "identity_role_cache_test"
private const val ACCOUNT_CACHE_REGION = "identity_account_cache_test"

/** The role wiring, with the defaults of `application.yml`. */
class RoleConfigTest {

    private val redisTemplate = aRedisTemplate()

    private val contextRunner = ApplicationContextRunner()
        .withInitializer(ConfigDataApplicationContextInitializer())
        // as in a Boot application: it splits comma separated lists and reads durations
        .withInitializer { it.beanFactory.conversionService = ApplicationConversionService.getSharedInstance() }
        .withBean(JdbcClient::class.java, Supplier { JdbcUtils.jdbcClient })
        .withBean(TransactionOperations::class.java, Supplier { JdbcUtils.transactions })
        .withBean(ObjectMapper::class.java, Supplier { ObjectMapper() })
        // the templates Spring Boot configures
        .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration::class.java))
        .withUserConfiguration(RoleConfig::class.java, CacheConfig::class.java)

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        redisTemplate.delete("${CACHE_REGION}_roles")
    }

    @Test
    fun `by default the role cache is off`() {
        contextRunner.run { context ->
            assertThat(context.getBean(RoleRepository::class.java)).isInstanceOf(JdbcRoleRepository::class.java)
        }
    }

    @Test
    fun `by default the default role and the administrator role cannot be deleted`() {
        contextRunner.run { context ->
            val roleRepository = context.getBean(RoleRepository::class.java)

            listOf("ROLE_USER", "VAUTHENTICATOR_ADMIN").forEach {
                assertThrows(ProtectedRoleFromDeletionException::class.java) { roleRepository.delete(it) }
            }
        }
    }

    @Test
    fun `evicting the whole role cache removes its entries`() {
        contextRunner
            .withPropertyValues("identity.cache.role.enabled=true", "identity.cache.role.name=$CACHE_REGION")
            .run { context ->
                @Suppress("UNCHECKED_CAST")
                val cache = context.getBean("roleCacheOperation") as CacheOperation<String, String>
                cache.put("roles", "a value")
                assertThat(cache.get("roles")).isEqualTo("a value")

                cache.evictAll()

                assertThat(cache.get("roles")).isNull()
            }
    }

    @Test
    fun `when the role cache is enabled roles are read through Redis until a write`() {
        contextRunner
            .withPropertyValues("identity.cache.role.enabled=true", "identity.cache.role.name=$CACHE_REGION")
            .run { context ->
                val roleRepository = context.getBean(RoleRepository::class.java)
                assertThat(roleRepository).isInstanceOf(CachedRoleRepository::class.java)
                roleRepository.save(Role("a_role", "A_ROLE"))
                assertThat(roleRepository.findAll()).containsExactly(Role("a_role", "A_ROLE"))

                JdbcUtils.jdbcClient.sql("DELETE FROM ROLE").update()
                assertThat(roleRepository.findAll()).containsExactly(Role("a_role", "A_ROLE"))

                roleRepository.delete("a_role")
                assertThat(roleRepository.findAll()).isEmpty()
                redisTemplate.delete("${CACHE_REGION}_roles")
            }
    }

    @Test
    fun `when the account cache is enabled deleting a role clears it`() {
        assertThatTheAccountCacheIsClearedBy { context ->
            context.getBean(RoleRepository::class.java).delete("a_role")
        }
    }

    @Test
    fun `when the account cache is enabled deleting a group clears it`() {
        assertThatTheAccountCacheIsClearedBy { context ->
            val groupRepository = context.getBean(GroupRepository::class.java)
            groupRepository.save(Group("a_group", "A_GROUP"))
            groupRepository.delete("a_group")
        }
    }

    private fun assertThatTheAccountCacheIsClearedBy(write: (ApplicationContext) -> Unit) {
        contextRunner
            .withPropertyValues(
                "identity.cache.account.enabled=true",
                "identity.cache.account.name=$ACCOUNT_CACHE_REGION"
            )
            .run { context ->
                @Suppress("UNCHECKED_CAST")
                val cache = context.getBean("accountCacheOperation") as CacheOperation<String, String>
                cache.put("an-account", "a value")

                write(context)

                assertThat(cache.get("an-account")).isNull()
            }
    }
}
