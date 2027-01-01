package com.vauthenticator.server.password.api

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.InvalidAccountValueException
import com.vauthenticator.server.account.domain.canBeStored
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.role.domain.PermissionValidator
import jakarta.servlet.http.HttpSession
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.noContent
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*

@RestController
@SessionAttributes("clientId")
class ResetPasswordEndPoint(
    private val permissionValidator: PermissionValidator,
    private val accountFlows: AccountFlows
) {

    @PutMapping("/api/reset-password-challenge")
    fun issueResetPasswordChallenge(
        @RequestBody request: ResetPasswordSendVerifyMailRequest,
        session: HttpSession,
        authentication: Authentication?
    ): ResponseEntity<Unit> {
        permissionValidator.validate(authentication, session, Scopes.from(Scope.RESET_PASSWORD))
        if (!request.email.canBeStored()) throw InvalidAccountValueException("email")
        accountFlows.issueResetPasswordChallenge(request.email)
        return noContent().build()
    }

    @PutMapping("/api/reset-password/{ticket}")
    fun resetPassword(@PathVariable ticket: String, @RequestBody request: ResetPasswordRequest): ResponseEntity<Unit> {
        accountFlows.resetPassword(ticket, request.newPassword)
        return noContent().build()
    }

}

data class ResetPasswordRequest(val newPassword: String)
data class ResetPasswordSendVerifyMailRequest(val email: String)