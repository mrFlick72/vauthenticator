package com.vauthenticator.identity.password.api

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.config.accountHolder
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.password.domain.UnknownAccountPasswordException
import com.vauthenticator.identity.password.domain.changepassword.ChangePassword
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

private const val CHANGE_PASSWORD = "admin:change-password"

/** The account holder of the access token sets a new password. */
@RestController
class ChangePasswordEndPoint(private val permissions: ApiPermissions, private val changePassword: ChangePassword) {

    @PutMapping("/api/accounts/password")
    fun changePassword(
        authentication: Authentication?,
        @RequestBody request: ChangePasswordRequestRepresentation
    ): ResponseEntity<Unit> {
        val userName = permissions.validate(authentication, CHANGE_PASSWORD).accountHolder()
        changePassword.execute(userName, request.pwd)
        return ResponseEntity.noContent().build()
    }

    // the authorization server's answers
    @ExceptionHandler(
        AccountNotFoundException::class,
        UnknownAccountPasswordException::class,
        PasswordPolicyViolation::class
    )
    fun exceptionHandler(): ResponseEntity<Unit> = ResponseEntity.internalServerError().build()
}

data class ChangePasswordRequestRepresentation(val pwd: String) {
    override fun toString(): String = "ChangePasswordRequestRepresentation(*****)"
}
