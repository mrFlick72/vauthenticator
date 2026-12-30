package com.vauthenticator.identity.account

import com.vauthenticator.identity.account.adapter.CachedAccountRepository
import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.adapter.redis.AccountCacheContentConverter
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.SaveAccount
import com.vauthenticator.identity.account.domain.UpdateAccountAsAdmin
import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallengeUponSignUpEventConsumer
import com.vauthenticator.identity.account.domain.emailverification.VerifyEMail
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.role.domain.Administration
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration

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

@Configuration(proxyBeanMethods = false)
class SignUpConfig {

    @Bean
    fun signUp(
        passwordPolicy: PasswordPolicy,
        passwordHasher: PasswordHasher,
        passwordHistoryRepository: PasswordHistoryRepository,
        accountRepository: AccountRepository,
        // never the cache: an account that exists counts at once
        @Qualifier("liveAccountRepository") liveAccountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ) = SignUp(
        passwordPolicy,
        passwordHasher,
        passwordHistoryRepository,
        accountRepository,
        liveAccountRepository,
        accountAdministration,
        eventsDispatcher,
        clock
    )
}

@Configuration(proxyBeanMethods = false)
class EmailVerificationConfig {

    @Bean
    fun issueEmailVerificationChallenge(
        accountRepository: AccountRepository,
        ticketCreator: TicketCreator,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        // required: the links of the challenges open the pages served there
        @Value("\${identity.front-channel-base-url}") frontChannelBaseUrl: String,
        clock: Clock,
        // the link carries an email-verification Ticket: it works only while the Ticket lives
        @Value("\${ticket.ttl.email-verification:24h}") emailVerificationTtl: Duration
    ) = IssueEmailVerificationChallenge(
        accountRepository,
        ticketCreator,
        eventsDispatcher,
        frontChannelBaseUrl,
        clock,
        emailVerificationTtl
    )

    @Bean
    fun verifyEMail(
        ticketRepository: TicketRepository,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration
    ) = VerifyEMail(ticketRepository, accountRepository, accountAdministration)

    @Bean
    fun issueEmailVerificationChallengeUponSignUpEventConsumer(
        issueEmailVerificationChallenge: IssueEmailVerificationChallenge
    ) = IssueEmailVerificationChallengeUponSignUpEventConsumer(issueEmailVerificationChallenge)
}
