package com.vauthenticator.server.password.api

import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.password.domain.resetpassword.ResetAccountPassword
import com.vauthenticator.server.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordRequest
import com.vauthenticator.server.role.domain.PermissionValidator
import com.vauthenticator.server.ticket.domain.TicketId
import jakarta.servlet.http.HttpSession
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.noContent
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*

@RestController
@SessionAttributes("clientId")
class ResetPasswordEndPoint(
    private val permissionValidator: PermissionValidator,
    private val issueResetPasswordChallenge: IssueResetPasswordChallenge,
    private val resetAccountPassword: ResetAccountPassword
) {

    @PutMapping("/api/reset-password-challenge")
    fun issueResetPasswordChallenge(
        @RequestBody request: ResetPasswordSendVerifyMailRequest,
        session: HttpSession,
        authentication: Authentication?
    ): ResponseEntity<Unit> {
        permissionValidator.validate(authentication, session, Scopes.from(Scope.RESET_PASSWORD))
        issueResetPasswordChallenge.issueFor(request.email)
        return noContent().build()
    }

    @PutMapping("/api/reset-password/{ticket}")
    fun resetPassword(@PathVariable ticket: String, @RequestBody request: ResetPasswordRequestRepresentation): ResponseEntity<Unit> {
        resetAccountPassword.resetPasswordFromMailChallenge(TicketId(ticket), ResetPasswordRequest(request.newPassword))
        return noContent().build()
    }

}

data class ResetPasswordRequestRepresentation(val newPassword: String)
data class ResetPasswordSendVerifyMailRequest(val email: String)