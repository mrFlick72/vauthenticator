package com.vauthenticator.identity.account

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.SaveAccount
import com.vauthenticator.identity.account.domain.UpdateAccountAsAdmin
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class AccountConfig {

    @Bean
    fun accountAdministration(administration: Administration) = AccountAdministration(administration)

    @Bean
    fun updateAccountAsAdmin(
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ) = UpdateAccountAsAdmin(accountRepository, accountAdministration, eventsDispatcher, clock)

    @Bean
    fun saveAccount(accountRepository: AccountRepository, accountAdministration: AccountAdministration) =
        SaveAccount(accountRepository, accountAdministration)
}

@Configuration(proxyBeanMethods = false)
class AccountRepositoryConfig {

    // for those who must not answer from the cache, such as the Password Check: only a qualified injection gets it
    @Bean(defaultCandidate = false)
    fun liveAccountRepository(jdbcClient: JdbcClient, transactions: TransactionOperations): AccountRepository =
        JdbcAccountRepository(jdbcClient, transactions)

    @Bean
    fun accountRepository(
        @Qualifier("liveAccountRepository") liveAccountRepository: AccountRepository,
        objectMapper: ObjectMapper,
        @Qualifier("accountCacheOperation") accountCacheOperation: ObjectProvider<CacheOperation<String, String>>
    ): AccountRepository = accountCacheOperation.ifAvailable
        ?.let { CachedAccountRepository(AccountCacheContentConverter(objectMapper), it, liveAccountRepository) }
        ?: liveAccountRepository
}
