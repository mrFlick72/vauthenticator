package com.vauthenticator.identity.password.api

import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

private const val RESET_PASSWORD = "admin:reset-password"

@RestController
class ResetPasswordEndPoint(
    private val permissions: ApiPermissions,
    private val issueResetPasswordChallenge: IssueResetPasswordChallenge,
    private val resetPassword: ResetPassword
) {

    @PutMapping("/api/reset-password-challenge")
    fun issueResetPasswordChallenge(
        authentication: Authentication?,
        @RequestBody request: ResetPasswordSendVerifyMailRequest
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, RESET_PASSWORD)
        issueResetPasswordChallenge.execute(request.email)
        return ResponseEntity.noContent().build()
    }

    // no token: the ticket is the authorization (`auth-server/docs/adr/0008`)
    @PutMapping("/api/reset-password/{ticket}")
    fun resetPassword(
        @PathVariable ticket: String,
        @RequestBody request: ResetPasswordRequest
    ): ResponseEntity<Unit> {
        resetPassword.execute(ticket, request.newPassword)
        return ResponseEntity.noContent().build()
    }
}

data class ResetPasswordRequest(val newPassword: String) {
    override fun toString(): String = "ResetPasswordRequest(*****)"
}

data class ResetPasswordSendVerifyMailRequest(val email: String) {
    override fun toString(): String = "ResetPasswordSendVerifyMailRequest(*****)"
}
