package com.vauthenticator.identity.password.api

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountPattern
import com.vauthenticator.identity.account.domain.InvalidAccountPatternException
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.config.clientAppId
import com.vauthenticator.platform.extensions.escapedForLog
import com.vauthenticator.identity.password.domain.lifecycle.InvalidPasswordLifeCycleIntervalException
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleBulkOutcome
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRule
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRules
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import java.time.Duration

private const val EDIT_PASSWORD_LIFECYCLE = "admin:password-lifecycle-editor"
private const val ACCOUNT_RULES_PATH = "/api/admin/accounts/{userName}/password/lifecycle"
private const val ACCOUNT_RULE_PATH = "$ACCOUNT_RULES_PATH/{action}"
private const val BULK_RULES_PATH = "/api/admin/accounts/password/lifecycle/{action}/bulk"

@RestController
class PasswordLifeCycleEndPoint(
    private val permissions: ApiPermissions,
    private val passwordLifeCycleRules: PasswordLifeCycleRules
) {

    private val logger = LoggerFactory.getLogger(PasswordLifeCycleEndPoint::class.java)

    @PutMapping(ACCOUNT_RULE_PATH)
    fun registerRule(
        @PathVariable userName: String,
        @PathVariable action: PasswordLifeCycleAction,
        @RequestBody request: PasswordLifeCycleRuleRequest,
        authentication: Authentication?
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, EDIT_PASSWORD_LIFECYCLE)

        passwordLifeCycleRules.register(userName, action, intervalOf(request.intervalSeconds))
        return ResponseEntity.noContent().build()
    }

    @GetMapping(ACCOUNT_RULES_PATH)
    fun rulesFor(
        @PathVariable userName: String,
        authentication: Authentication?
    ): ResponseEntity<List<PasswordLifeCycleRuleRepresentation>> {
        permissions.validate(authentication, EDIT_PASSWORD_LIFECYCLE)

        return ResponseEntity.ok(passwordLifeCycleRules.rulesFor(userName).map { it.toRepresentation() })
    }

    @DeleteMapping(ACCOUNT_RULE_PATH)
    fun removeRule(
        @PathVariable userName: String,
        @PathVariable action: PasswordLifeCycleAction,
        authentication: Authentication?
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, EDIT_PASSWORD_LIFECYCLE)

        passwordLifeCycleRules.remove(userName, action)
        return ResponseEntity.noContent().build()
    }

    @PostMapping(BULK_RULES_PATH)
    fun registerRuleForAccountPattern(
        @PathVariable action: PasswordLifeCycleAction,
        @RequestBody request: PasswordLifeCycleBulkRuleRequest,
        authentication: Authentication?
    ): ResponseEntity<PasswordLifeCycleBulkResult> {
        val token = permissions.validate(authentication, EDIT_PASSWORD_LIFECYCLE)

        val clientAppId = token.clientAppId()
        val pattern = accountPatternOf(request.accountPattern)
        val outcome = passwordLifeCycleRules.registerAll(pattern, action, intervalOf(request.intervalSeconds))
        return bulkResponseFor(outcome, "register", action, clientAppId)
    }

    @DeleteMapping(BULK_RULES_PATH)
    fun removeRuleForAccountPattern(
        @PathVariable action: PasswordLifeCycleAction,
        @RequestParam accountPattern: String,
        authentication: Authentication?
    ): ResponseEntity<PasswordLifeCycleBulkResult> {
        val token = permissions.validate(authentication, EDIT_PASSWORD_LIFECYCLE)

        val clientAppId = token.clientAppId()
        val pattern = accountPatternOf(accountPattern)
        val outcome = passwordLifeCycleRules.removeAll(pattern, action)
        return bulkResponseFor(outcome, "remove", action, clientAppId)
    }

    @ExceptionHandler(AccountNotFoundException::class)
    fun accountNotFoundExceptionHandler() = ResponseEntity.notFound().build<Unit>()

    @ExceptionHandler(InvalidPasswordLifeCycleIntervalException::class, InvalidAccountPatternException::class)
    fun invalidRequestExceptionHandler(ex: RuntimeException) =
        ResponseEntity.badRequest().body(ex.message)

    // a partly applied bulk request answers 207 with the usual body: which accounts were skipped, how many, and why
    // stay out of the response and only the count is logged (`auth-server/docs/adr/0018`)
    private fun bulkResponseFor(
        outcome: PasswordLifeCycleBulkOutcome,
        operation: String,
        action: PasswordLifeCycleAction,
        clientAppId: String
    ): ResponseEntity<PasswordLifeCycleBulkResult> {
        val body = PasswordLifeCycleBulkResult(outcome.applied)
        if (outcome.skipped == 0) {
            return ResponseEntity.ok(body)
        }
        // not the pattern: without a * it is an email
        logger.warn(
            "bulk {} of the {} password lifecycle rule by client app {} skipped {} accounts only an administrator can manage",
            operation, action, clientAppId.escapedForLog(), outcome.skipped
        )
        return ResponseEntity.status(HttpStatus.MULTI_STATUS).body(body)
    }

    private fun intervalOf(intervalSeconds: Long?): Duration =
        Duration.ofSeconds(
            intervalSeconds ?: throw InvalidPasswordLifeCycleIntervalException("The interval in seconds is mandatory")
        )

    private fun accountPatternOf(accountPattern: String?): AccountPattern =
        AccountPattern(accountPattern ?: throw InvalidAccountPatternException("The account pattern is mandatory"))
}

data class PasswordLifeCycleRuleRequest(val intervalSeconds: Long?)

data class PasswordLifeCycleBulkRuleRequest(val accountPattern: String?, val intervalSeconds: Long?)

data class PasswordLifeCycleBulkResult(val matchedAccounts: Int)

data class PasswordLifeCycleRuleRepresentation(
    val action: String,
    val intervalSeconds: Long,
    val creationDate: String,
    val lastEvaluationDate: String?,
    val nextEvaluationDate: String
)

private fun PasswordLifeCycleRule.toRepresentation() = PasswordLifeCycleRuleRepresentation(
    action = action.name,
    intervalSeconds = interval.seconds,
    creationDate = creationDate.toString(),
    lastEvaluationDate = lastEvaluationDate?.toString(),
    nextEvaluationDate = nextEvaluationDate().toString()
)
