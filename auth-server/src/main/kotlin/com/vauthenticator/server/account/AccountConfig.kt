package com.vauthenticator.server.account

import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.adapter.CachedAccountRepository
import com.vauthenticator.server.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.server.account.adapter.restclient.InternalTokenFactory
import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.AccountCacheContentConverter
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.AccountUpdateAdminAction
import com.vauthenticator.server.account.domain.SaveAccount
import com.vauthenticator.server.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.server.account.domain.emailverification.IssueEmailVerificationChallengeUponSignUpEventConsumer
import com.vauthenticator.server.account.domain.emailverification.VerifyEMailChallenge
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.password.domain.PasswordPolicy
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.role.domain.Administration
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketRepository
import java.time.Clock
import java.time.Duration
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings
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

    @Bean
    fun internalTokenFactory(
        keyRepository: KeyRepository,
        jwtEncoder: JwtEncoder,
        authorizationServerSettings: AuthorizationServerSettings,
        clock: Clock
    ) = InternalTokenFactory(keyRepository, jwtEncoder, authorizationServerSettings.issuer.orEmpty(), clock)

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
        ticketCreator: TicketCreator,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        @Value("\${vauthenticator.host}") frontChannelBaseUrl: String,
        clock: Clock,
        // the link carries an email-verification Ticket: it works only while the Ticket lives
        @Value("\${ticket.ttl.email-verification:24h}") emailVerificationTtl: Duration
    ) =
        IssueEmailVerificationChallenge(
            accountRepository,
            ticketCreator,
            eventsDispatcher,
            frontChannelBaseUrl,
            clock,
            emailVerificationTtl
        )

    @Bean
    fun verifyMailChallengeSent(
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        ticketRepository: TicketRepository
    ) =
        VerifyEMailChallenge(
            ticketRepository,
            accountRepository,
            accountAdministration
        )

    @Bean
    fun issueEmailVerificationChallengeUponSignUpEventConsumer(issueEmailVerificationChallenge: IssueEmailVerificationChallenge) =
        IssueEmailVerificationChallengeUponSignUpEventConsumer(issueEmailVerificationChallenge)
}


@Configuration(proxyBeanMethods = false)
class SingUpConfig {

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