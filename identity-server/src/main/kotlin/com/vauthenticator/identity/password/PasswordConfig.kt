package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.adapter.AccountCacheEvictingAccountPasswords
import com.vauthenticator.identity.password.adapter.jdbc.JdbcAccountPasswords
import com.vauthenticator.identity.password.adapter.jdbc.JdbcPasswordHistoryRepository
import com.vauthenticator.identity.password.adapter.spring.Argon2PasswordHasher
import com.vauthenticator.identity.password.adapter.spring.BcryptPasswordHasher
import com.vauthenticator.identity.password.domain.*
import com.vauthenticator.identity.password.domain.changepassword.ChangePassword
import com.vauthenticator.identity.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.identity.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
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
import java.time.Duration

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

@Configuration(proxyBeanMethods = false)
class ResetPasswordConfig {

    @Bean
    fun issueResetPasswordChallenge(
        accountRepository: AccountRepository,
        ticketCreator: TicketCreator,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        // required: the links of the challenges open the pages served there
        @Value("\${identity.front-channel-base-url}") frontChannelBaseUrl: String,
        clock: Clock,
        // the link carries a reset-password Ticket: it works only while the Ticket lives
        @Value("\${ticket.ttl.reset-password:15m}") resetPasswordTtl: Duration
    ) = IssueResetPasswordChallenge(
        accountRepository,
        ticketCreator,
        eventsDispatcher,
        frontChannelBaseUrl,
        clock,
        resetPasswordTtl
    )

    @Bean
    fun resetPassword(
        ticketRepository: TicketRepository,
        passwordPolicy: PasswordPolicy,
        passwordHasher: PasswordHasher,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        accountPasswords: AccountPasswords,
        passwordHistoryRepository: PasswordHistoryRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ) = ResetPassword(
        ticketRepository,
        passwordPolicy,
        passwordHasher,
        accountRepository,
        accountAdministration,
        accountPasswords,
        passwordHistoryRepository,
        eventsDispatcher,
        clock
    )
}

@Configuration(proxyBeanMethods = false)
class ChangePasswordConfig {

    @Bean
    fun changePassword(
        passwordPolicy: PasswordPolicy,
        passwordHasher: PasswordHasher,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        accountPasswords: AccountPasswords,
        passwordHistoryRepository: PasswordHistoryRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ) = ChangePassword(
        passwordPolicy,
        passwordHasher,
        accountRepository,
        accountAdministration,
        accountPasswords,
        passwordHistoryRepository,
        eventsDispatcher,
        clock
    )

    @Bean
    fun completeMandatoryPasswordChange(
        passwordPolicy: PasswordPolicy,
        passwordHasher: PasswordHasher,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        accountPasswords: AccountPasswords,
        passwordHistoryRepository: PasswordHistoryRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        clock: Clock
    ) = CompleteMandatoryPasswordChange(
        passwordPolicy,
        passwordHasher,
        accountRepository,
        accountAdministration,
        accountPasswords,
        passwordHistoryRepository,
        eventsDispatcher,
        clock
    )
}

@ConfigurationProperties(prefix = "password.policy")
data class PasswordPolicyConfigProp(
    val minSize: Int,
    val minSpecialSymbol: Int,
    val enablePasswordReusePrevention: Boolean
)
