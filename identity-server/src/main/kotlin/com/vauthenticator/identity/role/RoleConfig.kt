package com.vauthenticator.identity.role

import com.vauthenticator.identity.role.adapter.AccountCacheEvictingGroupRepository
import com.vauthenticator.identity.role.adapter.AccountCacheEvictingRoleRepository
import com.vauthenticator.identity.role.adapter.CachedRoleRepository
import com.vauthenticator.identity.role.adapter.jdbc.JdbcGroupRepository
import com.vauthenticator.identity.role.adapter.jdbc.JdbcRoleRepository
import com.vauthenticator.identity.role.adapter.redis.RoleCacheContentConverter
import com.vauthenticator.identity.role.adapter.security.SecurityContextAdministration
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.role.domain.GroupRepository
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.platform.cache.CacheOperation
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper

@Configuration(proxyBeanMethods = false)
class RoleConfig {

    @Bean
    fun groupRepository(
        jdbcClient: JdbcClient,
        transactions: TransactionOperations,
        @Qualifier("accountCacheOperation") accountCacheOperation: ObjectProvider<CacheOperation<String, String>>
    ): GroupRepository {
        val jdbcGroupRepository = JdbcGroupRepository(jdbcClient, transactions)
        return accountCacheOperation.ifAvailable
            ?.let { AccountCacheEvictingGroupRepository(jdbcGroupRepository, it) }
            ?: jdbcGroupRepository
    }

    @Bean
    fun roleRepository(
        jdbcClient: JdbcClient,
        objectMapper: ObjectMapper,
        @Value("\${identity.role.protected-from-delete}") protectedRoleFromDeletion: List<String>,
        @Qualifier("roleCacheOperation") roleCacheOperation: ObjectProvider<CacheOperation<String, String>>,
        @Qualifier("accountCacheOperation") accountCacheOperation: ObjectProvider<CacheOperation<String, String>>
    ): RoleRepository {
        val jdbcRoleRepository = JdbcRoleRepository(jdbcClient, protectedRoleFromDeletion)
        val roleRepository = roleCacheOperation.ifAvailable
            ?.let { CachedRoleRepository(RoleCacheContentConverter(objectMapper), it, jdbcRoleRepository) }
            ?: jdbcRoleRepository
        return accountCacheOperation.ifAvailable
            ?.let { AccountCacheEvictingRoleRepository(roleRepository, it) }
            ?: roleRepository
    }

    @Bean
    fun administration(): Administration = SecurityContextAdministration()
}
