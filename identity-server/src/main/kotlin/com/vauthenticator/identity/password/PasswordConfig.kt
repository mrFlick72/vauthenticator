package com.vauthenticator.identity.password

import com.vauthenticator.identity.password.adapter.AccountCacheEvictingAccountPasswords
import com.vauthenticator.identity.password.adapter.jdbc.JdbcAccountPasswords
import com.vauthenticator.identity.password.adapter.jdbc.JdbcPasswordHistoryRepository
import com.vauthenticator.identity.password.adapter.spring.Argon2PasswordHasher
import com.vauthenticator.identity.password.adapter.spring.BcryptPasswordHasher
import com.vauthenticator.identity.password.domain.*
import com.vauthenticator.platform.cache.CacheOperation
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Clock

@EnableConfigurationProperties(PasswordPolicyConfigProp::class)
@Configuration(proxyBeanMethods = false)
class PasswordConfig {

    @Bean
    fun accountPasswords(
        jdbcClient: JdbcClient,
        @Qualifier("accountCacheOperation") accountCacheOperation: ObjectProvider<CacheOperation<String, String>>
    ): AccountPasswords {
        val jdbcAccountPasswords = JdbcAccountPasswords(jdbcClient)
        return accountCacheOperation.ifAvailable
            ?.let { AccountCacheEvictingAccountPasswords(jdbcAccountPasswords, it) }
            ?: jdbcAccountPasswords
    }

    // The authorization server's conditions, as they are: the same configuration must pick the same algorithm in both,
    // or the copied hashes stop matching. One bean name for both, so both at once stop the start.
    @Bean("passwordHasher")
    @ConditionalOnProperty(prefix = "password-encoder.implementation", name = ["bcrypt"], matchIfMissing = true)
    fun bcryptPasswordHasher(): PasswordHasher = BcryptPasswordHasher(BCryptPasswordEncoder(12))

    @Bean("passwordHasher")
    @ConditionalOnProperty(prefix = "password-encoder.implementation", name = ["argon2"], matchIfMissing = false)
    fun argon2PasswordHasher(): PasswordHasher =
        Argon2PasswordHasher(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8())

    @Bean
    fun passwordHistoryRepository(
        @Value("\${password.password-history.history-evaluation-limit}") historyEvaluationLimit: Int,
        @Value("\${password.password-history.max-history-allowed-size}") maxHistoryAllowedSize: Int,
        clock: Clock,
        jdbcClient: JdbcClient
    ): PasswordHistoryRepository =
        JdbcPasswordHistoryRepository(historyEvaluationLimit, maxHistoryAllowedSize, clock, jdbcClient)

    @Bean
    fun passwordPolicy(
        passwordHasher: PasswordHasher,
        passwordHistoryRepository: PasswordHistoryRepository,
        passwordPolicyConfigProp: PasswordPolicyConfigProp
    ): PasswordPolicy {
        val passwordPolicies = mutableSetOf<PasswordPolicy>(
            MinimumCharacterPasswordPolicy(passwordPolicyConfigProp.minSize),
            SpecialCharacterPasswordPolicy(passwordPolicyConfigProp.minSpecialSymbol)
        )
        if (passwordPolicyConfigProp.enablePasswordReusePrevention) {
            passwordPolicies.add(ReusePreventionPasswordPolicy(passwordHasher, passwordHistoryRepository))
        }

        return CompositePasswordPolicy(passwordPolicies)
    }
}

@ConfigurationProperties(prefix = "password.policy")
data class PasswordPolicyConfigProp(
    val minSize: Int,
    val minSpecialSymbol: Int,
    val enablePasswordReusePrevention: Boolean
)
