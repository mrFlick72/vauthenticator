package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.adapter.AccountCacheEvictingFailedLoginLockRepository
import com.vauthenticator.identity.password.adapter.jdbc.JdbcFailedLoginLockRepository
import com.vauthenticator.identity.password.adapter.redis.RedisConsecutiveFailedLogins
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.CheckPassword
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.failedloginlock.ConsecutiveFailedLogins
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLock
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockConfig
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockRepository
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import java.time.Clock
import java.time.Duration

/** The Password Check and the Failed-Login Lock. */
@EnableConfigurationProperties(FailedLoginLockConfigProp::class)
@Configuration(proxyBeanMethods = false)
class PasswordCheckConfig {

    @Bean
    fun consecutiveFailedLogins(redisTemplate: StringRedisTemplate): ConsecutiveFailedLogins =
        RedisConsecutiveFailedLogins(redisTemplate)

    @Bean
    fun failedLoginLockRepository(
        jdbcClient: JdbcClient,
        @Qualifier("accountCacheOperation") accountCacheOperation: ObjectProvider<CacheOperation<String, String>>
    ): FailedLoginLockRepository {
        val jdbcFailedLoginLockRepository = JdbcFailedLoginLockRepository(jdbcClient)
        return accountCacheOperation.ifAvailable
            ?.let { AccountCacheEvictingFailedLoginLockRepository(jdbcFailedLoginLockRepository, it) }
            ?: jdbcFailedLoginLockRepository
    }

    @Bean
    fun failedLoginLock(
        // never the cached accounts: a lock counts at once
        @Qualifier("liveAccountRepository") accountRepository: AccountRepository,
        failedLoginLockRepository: FailedLoginLockRepository,
        consecutiveFailedLogins: ConsecutiveFailedLogins,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock,
        config: FailedLoginLockConfigProp
    ) = FailedLoginLock(
        accountRepository,
        failedLoginLockRepository,
        consecutiveFailedLogins,
        eventsDispatcher,
        clock,
        FailedLoginLockConfig(config.threshold, config.duration)
    )

    @Bean
    fun checkPassword(
        // never the cached accounts: a lock, a changed role or a changed state counts at once
        @Qualifier("liveAccountRepository") accountRepository: AccountRepository,
        accountPasswords: AccountPasswords,
        passwordHasher: PasswordHasher,
        failedLoginLock: FailedLoginLock
    ) = CheckPassword(accountRepository, accountPasswords, passwordHasher, failedLoginLock)
}

// the keys and defaults the authorization server had, so an installation copies its own values
@ConfigurationProperties("login.failed-login-lock")
data class FailedLoginLockConfigProp(
    val threshold: Long = 5,
    val duration: Duration = Duration.ofMinutes(1)
)
