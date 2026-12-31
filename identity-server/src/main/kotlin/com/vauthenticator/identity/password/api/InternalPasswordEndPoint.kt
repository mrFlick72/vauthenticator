package com.vauthenticator.identity.password.api

import com.fasterxml.jackson.annotation.JsonInclude
import com.vauthenticator.identity.config.InternalAccount
import com.vauthenticator.identity.config.InternalEndPoint
import com.vauthenticator.identity.config.InternalRequestContext
import com.vauthenticator.identity.config.internalRepresentation
import com.vauthenticator.identity.password.domain.CheckPassword
import com.vauthenticator.identity.password.domain.PasswordCheck
import com.vauthenticator.identity.password.domain.RefusalReason
import com.vauthenticator.identity.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.identity.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/** What the authorization server asks about passwords, on behalf of the browser it is serving. */
@InternalEndPoint
class InternalPasswordEndPoint(
    private val checkPassword: CheckPassword,
    private val issueResetPasswordChallenge: IssueResetPasswordChallenge,
    private val resetPassword: ResetPassword,
    private val completeMandatoryPasswordChange: CompleteMandatoryPasswordChange
) {

    // a refusal is an answer, not an error: the login shows it
    @PostMapping("/internal/password-check")
    fun checkPassword(@RequestBody request: PasswordCheckRequest): PasswordCheckAnswer {
        request.context.actFor()
        return when (val check = checkPassword.execute(request.username, request.password, request.clientAppId)) {
            is PasswordCheck.Proven ->
                PasswordCheckAnswer(PasswordCheckOutcome.PROVEN, account = check.account.internalRepresentation())

            is PasswordCheck.Refused -> PasswordCheckAnswer(PasswordCheckOutcome.REFUSED, reason = check.reason)
        }
    }

    @PostMapping("/internal/reset-password-challenge")
    fun issueResetPasswordChallenge(
        @RequestBody request: InternalResetPasswordChallengeRequest
    ): ResponseEntity<Unit> {
        request.context.actFor()
        issueResetPasswordChallenge.execute(request.email)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/internal/password-reset")
    fun resetPassword(@RequestBody request: InternalPasswordResetRequest): ResponseEntity<Unit> {
        request.context.actFor()
        resetPassword.execute(request.ticket, request.newPassword)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/internal/mandatory-password-change")
    fun completeMandatoryPasswordChange(
        @RequestBody request: InternalMandatoryPasswordChangeRequest
    ): ResponseEntity<Unit> {
        request.context.actFor()
        completeMandatoryPasswordChange.execute(request.username, request.newPassword)
        return ResponseEntity.noContent().build()
    }
}

data class PasswordCheckRequest(
    val username: String,
    val password: String,
    val clientAppId: String? = null,
    val context: InternalRequestContext
) {
    override fun toString(): String = "PasswordCheckRequest(*****)"
}

enum class PasswordCheckOutcome { PROVEN, REFUSED }

// the account when proven, the reason when refused
@JsonInclude(JsonInclude.Include.NON_NULL)
data class PasswordCheckAnswer(
    val outcome: PasswordCheckOutcome,
    val reason: RefusalReason? = null,
    val account: InternalAccount? = null
)

data class InternalResetPasswordChallengeRequest(val email: String, val context: InternalRequestContext) {
    override fun toString(): String = "InternalResetPasswordChallengeRequest(*****)"
}

data class InternalPasswordResetRequest(
    val ticket: String,
    val newPassword: String,
    val context: InternalRequestContext
) {
    override fun toString(): String = "InternalPasswordResetRequest(*****)"
}

data class InternalMandatoryPasswordChangeRequest(
    val username: String,
    val newPassword: String,
    val context: InternalRequestContext
) {
    override fun toString(): String = "InternalMandatoryPasswordChangeRequest(*****)"
}
