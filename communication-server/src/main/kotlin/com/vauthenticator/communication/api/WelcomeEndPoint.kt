package com.vauthenticator.communication.api

import com.vauthenticator.communication.domain.welcome.AccountNotFoundException
import com.vauthenticator.communication.domain.welcome.ResendWelcome
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/** The Welcome Resend, with the contract and scope it had on the authorization server before root `docs/adr/0003`. */
@RestController
class WelcomeEndPoint(
    private val resendWelcome: ResendWelcome,
    private val permissions: ApiPermissions
) {

    @PutMapping("/api/sign-up/welcome")
    fun welcome(authentication: Authentication?, @RequestBody request: WelcomeRepresentation): ResponseEntity<Unit> {
        permissions.validate(authentication, WELCOME)
        resendWelcome.execute(request.email)
        return ResponseEntity.noContent().build()
    }

    @ExceptionHandler(AccountNotFoundException::class)
    fun accountNotFound() = ResponseEntity.notFound().build<Unit>()
}

data class WelcomeRepresentation(val email: String)
