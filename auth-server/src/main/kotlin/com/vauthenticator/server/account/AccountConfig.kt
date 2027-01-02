package com.vauthenticator.server.account

import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.adapter.CachedAccountRepository
import com.vauthenticator.server.account.adapter.cache.AccountCacheContentConverter
import com.vauthenticator.server.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.AccountUpdateAdminAction
import com.vauthenticator.server.account.domain.SaveAccount
import com.vauthenticator.server.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.server.account.domain.emailverification.IssueEmailVerificationChallengeUponSignUpEventConsumer
import com.vauthenticator.server.account.domain.emailverification.VerifyEMailChallenge
import com.vauthenticator.server.account.domain.signup.SignUpEventConsumer
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.mfa.domain.MfaMethodsEnrollment
import com.vauthenticator.server.mfa.domain.MfaMethodsEnrollmentAssociation
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.password.domain.PasswordHistoryRepository
import com.vauthenticator.server.password.domain.PasswordPolicy
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.role.domain.Administration
import com.vauthenticator.server.ticket.domain.TicketRepository
import java.time.Clock
import java.time.Duration
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.ObjectMapper

@Configuration(proxyBeanMethods = false)
class AccountConfig {

    @Bean
    fun accountAdministration(administration: Administration): AccountAdministration =
        AccountAdministration(administration)

    @Bean
    fun changeAccountEnabling(
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ): AccountUpdateAdminAction =
        AccountUpdateAdminAction(accountRepository, accountAdministration, eventsDispatcher, clock)

    @Bean
    fun saveAccount(accountRepository: AccountRepository, accountAdministration: AccountAdministration): SaveAccount =
        SaveAccount(accountRepository, accountAdministration)

}

@Configuration(proxyBeanMethods = false)
class AccountRepositoryConfig {

    @Bean("accountRepository")
    fun accountRepository(
        jdbcClient: JdbcClient,
        objectMapper: ObjectMapper,
        @Qualifier("accountCacheOperation") accountCacheOperation: ObjectProvider<CacheOperation<String, String>>
    ): AccountRepository {
        val jdbcAccountRepository = JdbcAccountRepository(jdbcClient)
        return accountCacheOperation.ifAvailable
            ?.let { CachedAccountRepository(AccountCacheContentConverter(objectMapper), it, jdbcAccountRepository) }
            ?: jdbcAccountRepository
    }
}


@Configuration(proxyBeanMethods = false)
class EMailVerificationConfig {

    @Bean
    fun issueEmailVerificationChallenge(
        accountRepository: AccountRepository,
        mfaMethodsEnrollment: MfaMethodsEnrollment,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        @Value("\${vauthenticator.host}") frontChannelBaseUrl: String,
        clock: Clock,
        // the link carries an email-verification Ticket: it works only while the Ticket lives
        @Value("\${ticket.ttl.email-verification:24h}") emailVerificationTtl: Duration
    ) =
        IssueEmailVerificationChallenge(
            accountRepository,
            mfaMethodsEnrollment,
            eventsDispatcher,
            frontChannelBaseUrl,
            clock,
            emailVerificationTtl
        )

    @Bean
    fun verifyMailChallengeSent(
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        ticketRepository: TicketRepository,
        mfaMethodsEnrollmentAssociation: MfaMethodsEnrollmentAssociation
    ) =
        VerifyEMailChallenge(
            ticketRepository,
            accountRepository,
            accountAdministration,
            mfaMethodsEnrollmentAssociation
        )

    @Bean
    fun issueEmailVerificationChallengeUponSignUpEventConsumer(issueEmailVerificationChallenge: IssueEmailVerificationChallenge) =
        IssueEmailVerificationChallengeUponSignUpEventConsumer(issueEmailVerificationChallenge)
}


@Configuration(proxyBeanMethods = false)
class SingUpConfig {

    @Bean
    fun signUpEventConsumer(passwordHistoryRepository: PasswordHistoryRepository) =
        SignUpEventConsumer(passwordHistoryRepository)

    @Bean
    fun signUpUseCase(
        passwordPolicy: PasswordPolicy,
        clientAccountRepository: ClientApplicationRepository,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        vAuthenticatorPasswordEncoder: VAuthenticatorPasswordEncoder,
        vAuthenticatorEventsDispatcher : EventsDispatcher<VAuthenticatorEvent>
    ): SignUpUse =
        SignUpUse(
            passwordPolicy,
            accountRepository,
            accountAdministration,
            vAuthenticatorPasswordEncoder,
            vAuthenticatorEventsDispatcher
        )

}