package com.vauthenticator.identity.password.domain.lifecycle

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.platform.extensions.toSha256
import org.slf4j.LoggerFactory

private const val SIZE = 100

/** Applies every rule that is due, page by page. One failing rule does not stop the others. */
class EvaluatePasswordLifeCycleRules(
    private val passwordLifeCycleRepository: PasswordLifeCycleRepository,
    private val passwordLifeCycleExecutor: PasswordLifeCycleExecutor,
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    fun execute() {
        var rules = passwordLifeCycleRepository.findAllRulesAfter(after = null, size = SIZE)
        while (rules.isNotEmpty()) {
            rules.forEach { rule -> executeIsolated(rule) }
            rules = passwordLifeCycleRepository.findAllRulesAfter(after = rules.last(), size = SIZE)
        }
    }

    private fun executeIsolated(rule: PasswordLifeCycleRule) {
        try {
            try {
                passwordLifeCycleExecutor.execute(rule)
            } catch (e: AccountNotFoundException) {
                logger.warn(
                    "Password lifecycle rule {} of account {} is removed: the account does not exist",
                    rule.action, rule.userName.toSha256()
                )
                passwordLifeCycleRepository.delete(rule.userName, rule.action)
            }
        } catch (e: RuntimeException) {
            // not the message or the stack trace: a database error repeats the values of the row
            logger.error(
                "Password lifecycle rule {} of account {} failed: {}",
                rule.action, rule.userName.toSha256(), e.javaClass.name
            )
        }
    }
}
