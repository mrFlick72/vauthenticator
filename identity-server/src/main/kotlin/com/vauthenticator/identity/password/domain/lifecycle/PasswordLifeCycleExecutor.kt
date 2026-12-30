package com.vauthenticator.identity.password.domain.lifecycle

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.platform.extensions.toSha256
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDateTime

// no client app asks for what a rule does: the authorization server's name for itself
private const val SYSTEM_CLIENT_APP_ID = "vauthenticator-system"

class PasswordLifeCycleExecutor(
    private val strategies: List<PasswordLifeCycleStrategy>
) {
    fun execute(rule: PasswordLifeCycleRule) {
        val strategy = strategies.find { it.canHandle(rule) }
        strategy?.execute(rule) ?: throw NoopPasswordLifeCycleStrategyException(rule)
    }
}

interface PasswordLifeCycleStrategy {
    fun execute(rule: PasswordLifeCycleRule)
    fun canHandle(rule: PasswordLifeCycleRule): Boolean
}

class NoopPasswordLifeCycleStrategyException(rule: PasswordLifeCycleRule) :
    RuntimeException("No strategy found for action: ${rule.action}")

interface PasswordLifeCycleStrategyImplementation {
    /**
     * Returns the account with the action applied, or null when the action is already in effect.
     */
    fun apply(account: Account): Account?
    fun canHandle(rule: PasswordLifeCycleRule): Boolean
}

class BasePasswordLifeCycleStrategy(
    private val clock: Clock,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val passwordLifeCycleRepository: PasswordLifeCycleRepository,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val implementation: PasswordLifeCycleStrategyImplementation
) : PasswordLifeCycleStrategy {

    private val logger = LoggerFactory.getLogger(javaClass)

    override fun execute(rule: PasswordLifeCycleRule) {
        val now = LocalDateTime.now(clock)
        if (!rule.isDue(now)) {
            // the rule of a missing account goes even before it is due
            accountRepository.accountFor(rule.userName) ?: throw accountNotFound()
            logger.info("Password lifecycle rule {} not expired yet for account {}", rule.action, rule.userName.toSha256())
            return
        }

        if (applyToStoredAccount(rule.userName)) {
            eventsDispatcher.dispatch(
                PasswordLifeCycleActionAppliedEvent(rule.userName, SYSTEM_CLIENT_APP_ID, clock.instant(), rule.action)
            )
        }

        if (rule.action.oneShot) {
            passwordLifeCycleRepository.delete(rule.userName, rule.action)
        } else {
            passwordLifeCycleRepository.updateLastEvaluationDate(rule, now)
        }
    }

    override fun canHandle(rule: PasswordLifeCycleRule): Boolean {
        return implementation.canHandle(rule)
    }

    // decided on the stored account, locked: a cached one could be stale, and would overwrite what changed since
    private fun applyToStoredAccount(userName: String): Boolean {
        var applied = false
        accountRepository.update(userName) { stored ->
            implementation.apply(stored)
                ?.also {
                    accountAdministration.checkSave(stored, it)
                    applied = true
                }
                ?: stored
        } ?: throw accountNotFound()
        return applied
    }

    private fun accountNotFound() = AccountNotFoundException("account not found")
}

class PasswordResetPasswordLifeCycleStrategyImplementation : PasswordLifeCycleStrategyImplementation {
    override fun apply(account: Account): Account? =
        if (account.mandatoryAction == AccountMandatoryAction.RESET_PASSWORD) {
            null
        } else {
            account.copy(mandatoryAction = AccountMandatoryAction.RESET_PASSWORD)
        }

    override fun canHandle(rule: PasswordLifeCycleRule): Boolean {
        return rule.action == PasswordLifeCycleAction.PASSWORD_RESET
    }
}

class AccountLockPasswordLifeCycleStrategyImplementation : PasswordLifeCycleStrategyImplementation {
    override fun apply(account: Account): Account? =
        if (account.accountNonLocked || account.lockedUntil != null) {
            account.lock()
        } else {
            null
        }

    override fun canHandle(rule: PasswordLifeCycleRule): Boolean {
        return rule.action == PasswordLifeCycleAction.ACCOUNT_LOCK
    }
}
