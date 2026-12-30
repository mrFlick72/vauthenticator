package com.vauthenticator.identity.account

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.config.CacheConfig
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils
import com.vauthenticator.identity.support.RedisUtils.aRedisTemplate
import com.vauthenticator.platform.extensions.toSha256
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper
import java.util.function.Supplier

private const val CACHE_REGION = "identity_account_cache_test"
private const val CACHE_KEY = "${CACHE_REGION}_$EMAIL"

/** The account repository wiring, with the defaults of `application.yml`. */
class AccountConfigTest {

    private val redisTemplate = aRedisTemplate()

    private val contextRunner = ApplicationContextRunner()
        .withInitializer(ConfigDataApplicationContextInitializer())
        .withInitializer { it.beanFactory.conversionService = ApplicationConversionService.getSharedInstance() }
        .withBean(JdbcClient::class.java, Supplier { JdbcUtils.jdbcClient })
        .withBean(TransactionOperations::class.java, Supplier { JdbcUtils.transactions })
        .withBean(ObjectMapper::class.java, Supplier { ObjectMapper() })
        .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration::class.java))
        .withUserConfiguration(AccountRepositoryConfig::class.java, CacheConfig::class.java)

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        redisTemplate.delete(CACHE_KEY)
    }

    @Test
    fun `by default the account cache is off`() {
        contextRunner.run { context ->
            assertThat(context.getBean(AccountRepository::class.java)).isInstanceOf(JdbcAccountRepository::class.java)
        }
    }

    @Test
    fun `when the account cache is enabled accounts are read through Redis, without their password`() {
        contextRunner
            .withPropertyValues("identity.cache.account.enabled=true", "identity.cache.account.name=$CACHE_REGION")
            .run { context ->
                val accountRepository = context.getBean(AccountRepository::class.java)
                assertThat(accountRepository).isInstanceOf(CachedAccountRepository::class.java)
                accountRepository.create(anAccount(), A_PASSWORD_HASH)

                accountRepository.accountFor(EMAIL)

                val cached = redisTemplate.opsForHash<String, String>().get(CACHE_KEY, CACHE_KEY.toSha256())
                assertThat(cached).contains(EMAIL).doesNotContain("password", A_PASSWORD_HASH)
                redisTemplate.delete(CACHE_KEY)
            }
    }
}
