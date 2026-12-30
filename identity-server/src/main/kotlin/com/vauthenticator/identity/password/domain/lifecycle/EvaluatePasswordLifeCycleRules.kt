package com.vauthenticator.identity.password.domain.lifecycle

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.platform.extensions.toSha256
import org.slf4j.LoggerFactory
import java.sql.SQLException

private const val SIZE = 100
private const val MAX_CAUSES = 16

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
            val causes = causesOf(e)
            logger.error(
                "Password lifecycle rule {} of account {} failed: {}, root cause {}, SQLState {}",
                rule.action, rule.userName.toSha256(), e.javaClass.name, causes.last().javaClass.name,
                causes.filterIsInstance<SQLException>().firstNotNullOfOrNull { it.sqlState } ?: "none"
            )
        }
    }

    // bounded: a chain of causes can loop
    private fun causesOf(e: Throwable) = generateSequence(e) { it.cause }.take(MAX_CAUSES).toList()
}
