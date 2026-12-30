package com.vauthenticator.identity.password

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.adapter.jdbc.JdbcPasswordLifeCycleRepository
import com.vauthenticator.identity.password.adapter.scheduling.PasswordLifeCycleJob
import com.vauthenticator.identity.password.domain.lifecycle.AccountLockPasswordLifeCycleStrategyImplementation
import com.vauthenticator.identity.password.domain.lifecycle.BasePasswordLifeCycleStrategy
import com.vauthenticator.identity.password.domain.lifecycle.EvaluatePasswordLifeCycleRules
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleExecutor
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRepository
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRules
import com.vauthenticator.identity.password.domain.lifecycle.PasswordResetPasswordLifeCycleStrategyImplementation
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.Clock

/** The password lifecycle rules and the job that applies them. */
@EnableScheduling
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
        passwordLifeCycleRepository: PasswordLifeCycleRepository
    ) = PasswordLifeCycleRules(clock, accountRepository, accountAdministration, passwordLifeCycleRepository)

    @Bean
    fun passwordLifeCycleExecutor(
        clock: Clock,
        accountRepository: AccountRepository,
        accountAdministration: AccountAdministration,
        passwordLifeCycleRepository: PasswordLifeCycleRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>
    ) = PasswordLifeCycleExecutor(
        listOf(
            PasswordResetPasswordLifeCycleStrategyImplementation(),
            AccountLockPasswordLifeCycleStrategyImplementation()
        ).map {
            BasePasswordLifeCycleStrategy(
                clock,
                accountRepository,
                accountAdministration,
                passwordLifeCycleRepository,
                eventsDispatcher,
                it
            )
        }
    )

    @Bean
    fun evaluatePasswordLifeCycleRules(
        passwordLifeCycleRepository: PasswordLifeCycleRepository,
        passwordLifeCycleExecutor: PasswordLifeCycleExecutor
    ) = EvaluatePasswordLifeCycleRules(passwordLifeCycleRepository, passwordLifeCycleExecutor)

    @Bean
    fun passwordLifeCycleJob(evaluatePasswordLifeCycleRules: EvaluatePasswordLifeCycleRules) =
        PasswordLifeCycleJob(evaluatePasswordLifeCycleRules)
}
