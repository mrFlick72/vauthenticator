package com.vauthenticator.identity.config

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.password.domain.UnknownAccountPasswordException
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.HandlerMapping

enum class InternalRefusalReason { PASSWORD_POLICY, ACCOUNT_EXISTS, INVALID_TICKET, ACCOUNT_NOT_FOUND }

/** Why the internal API did not do what was asked: the authorization server shows its own page for each reason. */
data class InternalRefusal(val reason: InternalRefusalReason, val message: String)

/** The refusals of the internal API. The REST API keeps its statuses. */
@RestControllerAdvice(annotations = [InternalEndPoint::class])
class InternalApiExceptionAdvice {

    private val logger = LoggerFactory.getLogger(InternalApiExceptionAdvice::class.java)

    // the message is the policy's own, which says what the password lacks and never what it is
    @ExceptionHandler(PasswordPolicyViolation::class)
    fun passwordPolicy(ex: PasswordPolicyViolation) =
        refusal(InternalRefusalReason.PASSWORD_POLICY, ex.message.orEmpty())

    @ExceptionHandler(AccountRegistrationException::class)
    fun accountExists() = refusal(InternalRefusalReason.ACCOUNT_EXISTS, "the account already exists")

    @ExceptionHandler(InvalidTicketException::class)
    fun invalidTicket() =
        refusal(InternalRefusalReason.INVALID_TICKET, "the ticket is not valid: unknown, used or expired")

    @ExceptionHandler(AccountNotFoundException::class, UnknownAccountPasswordException::class)
    fun accountNotFound() = refusal(InternalRefusalReason.ACCOUNT_NOT_FOUND, "there is no such account")

    // handled here because Spring would log why, quoting the body, which may hold a password
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(request: HttpServletRequest): ResponseEntity<Unit> {
        // the pattern of the endpoint, not the path the caller wrote
        logger.warn(
            "a request to {} could not be read",
            request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)
        )
        return ResponseEntity.badRequest().build()
    }

    private fun refusal(reason: InternalRefusalReason, message: String) =
        ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(InternalRefusal(reason, message))
}
