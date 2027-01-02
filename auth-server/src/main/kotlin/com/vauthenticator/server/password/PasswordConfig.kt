package com.vauthenticator.server.password

import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.password.adapter.jdbc.JdbcPasswordHistoryRepository
import com.vauthenticator.server.password.adapter.jdbc.JdbcPasswordLifeCycleRepository
import com.vauthenticator.server.password.domain.*
import com.vauthenticator.server.password.domain.changepassword.ChangePassword
import com.vauthenticator.server.password.domain.changepassword.ChangePasswordEventConsumer
import com.vauthenticator.server.password.domain.lifecycle.AccountLockPasswordLifeCycleStrategyImplementation
import com.vauthenticator.server.password.domain.lifecycle.BasePasswordLifeCycleStrategy
import com.vauthenticator.server.password.domain.lifecycle.PasswordLifeCycleExecutor
import com.vauthenticator.server.password.domain.lifecycle.PasswordLifeCycleExecutorJob
import com.vauthenticator.server.password.domain.lifecycle.PasswordLifeCycleRepository
import com.vauthenticator.server.password.domain.lifecycle.PasswordLifeCycleRules
import com.vauthenticator.server.password.domain.lifecycle.PasswordResetPasswordLifeCycleStrategyImplementation
import com.vauthenticator.server.password.domain.resetpassword.ResetAccountPassword
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordEventConsumer
import com.vauthenticator.server.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketRepository
import java.time.Clock
import java.time.Duration
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@EnableConfigurationProperties(PasswordGeneratorConfigProp::class, PasswordPolicyConfigProp::class)
@Configuration(proxyBeanMethods = false)
class PasswordConfig {

    @Bean
    fun changePasswordEventConsumer(passwordHistoryRepository: PasswordHistoryRepository) =
        ChangePasswordEventConsumer(passwordHistoryRepository)

    @Bean
    fun resetPasswordEventConsumer(passwordHistoryRepository: PasswordHistoryRepository) =
        ResetPasswordEventConsumer(passwordHistoryRepository)

    @Bean
    fun passwordPolicy(
        reusePreventionPasswordPolicy: PasswordPolicy,
        passwordPolicyConfigProp: PasswordPolicyConfigProp
    ): CompositePasswordPolicy {
        val passwordPolicies = mutableSetOf(
            MinimumCharacterPasswordPolicy(passwordPolicyConfigProp.minSize),
            SpecialCharacterPasswordPolicy(passwordPolicyConfigProp.minSpecialSymbol)
        )
        if (passwordPolicyConfigProp.enablePasswordReusePrevention) {
            passwordPolicies.add(reusePreventionPasswordPolicy)
        }

        return CompositePasswordPolicy(
            passwordPolicies
        )
    }

    @Bean
    fun reusePreventionPasswordPolicy(
        passwordEncoder: VAuthenticatorPasswordEncoder,
        passwordHistoryRepository: PasswordHistoryRepository
    ) = ReusePreventionPasswordPolicy(
        passwordEncoder,
        passwordHistoryRepository
    )

    @Bean("passwordHistoryRepository")
    fun jdbcPasswordHistoryRepository(
        @Value("\${password.password-history.history-evaluation-limit}") historyEvaluationLimit: Int,
        @Value("\${password.password-history.max-history-allowed-size}") maxHistoryAllowedSize: Int,
        jdbcClient: JdbcClient
    ): JdbcPasswordHistoryRepository = JdbcPasswordHistoryRepository(
        historyEvaluationLimit,
        maxHistoryAllowedSize,
        Clock.systemUTC(),
        jdbcClient
    )

    @Bean
    fun changePassword(
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        passwordPolicy: PasswordPolicy,
        passwordEncoder: VAuthenticatorPasswordEncoder,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration
    ) =
        ChangePassword(eventsDispatcher, passwordPolicy, passwordEncoder, accountRepository, accountAdministration)

    @Bean
    fun passwordGenerator(passwordGeneratorConfigProp: PasswordGeneratorConfigProp) =
        PasswordGenerator(
            PasswordGeneratorCriteria(
                upperCaseCharactersSize = passwordGeneratorConfigProp.upperCaseCharactersSize,
                lowerCaseCharactersSize = passwordGeneratorConfigProp.lowerCaseCharactersSize,
                specialCharactersSize = passwordGeneratorConfigProp.specialCharactersSize,
                numberCharactersSize = passwordGeneratorConfigProp.numberCharactersSize
            )
        )
}

@ConfigurationProperties(prefix = "password.generator-criteria")
data class PasswordGeneratorConfigProp(
    val upperCaseCharactersSize: Int,
    val lowerCaseCharactersSize: Int,
    val specialCharactersSize: Int,
    val numberCharactersSize: Int
)

@ConfigurationProperties(prefix = "password.policy")
data class PasswordPolicyConfigProp(
    val minSize: Int,
    val minSpecialSymbol: Int,
    val enablePasswordReusePrevention: Boolean
)


@Configuration(proxyBeanMethods = false)
class ResetPasswordConfig {

    @Bean
    fun issueResetPasswordChallenge(
        accountRepository: AccountRepository,
        ticketCreator: TicketCreator,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        @Value("\${vauthenticator.host}") frontChannelBaseUrl: String,
        clock: Clock,
        // the link carries a reset-password Ticket: it works only while the Ticket lives
        @Value("\${ticket.ttl.reset-password:15m}") resetPasswordTtl: Duration
    ) =
        IssueResetPasswordChallenge(
            accountRepository,
            ticketCreator,
            eventsDispatcher,
            frontChannelBaseUrl,
            clock,
            resetPasswordTtl
        )

    @Bean
    fun resetPasswordChallengeSent(
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        vAuthenticatorPasswordEncoder: VAuthenticatorPasswordEncoder,
        passwordPolicy: PasswordPolicy,
        ticketRepository: TicketRepository
    ) =
        ResetAccountPassword(
            eventsDispatcher,
            accountRepository,
            accountAdministration,
            vAuthenticatorPasswordEncoder,
            passwordPolicy,
            ticketRepository
        )
}

@Configuration(proxyBeanMethods = false)
class PasswordLifeCycleConfig {

    @Bean
    fun passwordLifeCycleRepository(jdbcClient: JdbcClient): PasswordLifeCycleRepository =
        JdbcPasswordLifeCycleRepository(jdbcClient)

    @Bean
    fun passwordLifeCycleRules(
        clock: Clock,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        passwordLifeCycleRepository: PasswordLifeCycleRepository,
    ) = PasswordLifeCycleRules(clock, accountRepository, accountAdministration, passwordLifeCycleRepository)

    @Bean
    fun passwordLifeCycleExecutor(
        clock: Clock,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        passwordLifeCycleRepository: PasswordLifeCycleRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    ) = PasswordLifeCycleExecutor(
        listOf(
            BasePasswordLifeCycleStrategy(
                clock,
                accountRepository,
                accountAdministration,
                passwordLifeCycleRepository,
                eventsDispatcher,
                PasswordResetPasswordLifeCycleStrategyImplementation()
            ),
            BasePasswordLifeCycleStrategy(
                clock,
                accountRepository,
                accountAdministration,
                passwordLifeCycleRepository,
                eventsDispatcher,
                AccountLockPasswordLifeCycleStrategyImplementation()
            ),
        ),
    )

    @Bean
    fun passwordLifeCycleExecutorJob(
        passwordLifeCycleRepository: PasswordLifeCycleRepository,
        passwordLifeCycleExecutor: PasswordLifeCycleExecutor,
    ) = PasswordLifeCycleExecutorJob(
        passwordLifeCycleRepository,
        passwordLifeCycleExecutor,
    )
}

@Service
class PasswordLifeCycleExecutorJobTaskConfig(
    private val passwordLifeCycleExecutorJob: PasswordLifeCycleExecutorJob
) {

    @Scheduled(cron = "\${password.password-life-cycle.cron:0 0 * * * *}")
    fun run() {
        passwordLifeCycleExecutorJob.execute()
    }
}