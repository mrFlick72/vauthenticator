package com.vauthenticator.identity.account.api

import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.identity.config.ApiPermissions
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

private const val MAIL_VERIFY = "admin:email-verify"

@RestController
class EMailVerificationEndPoint(
    private val permissions: ApiPermissions,
    private val issueEmailVerificationChallenge: IssueEmailVerificationChallenge
) {

    @PutMapping("/api/verify-challenge")
    fun issueEmailVerificationChallenge(
        authentication: Authentication?,
        @RequestBody request: EMailVerificationRequest
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, MAIL_VERIFY)
        issueEmailVerificationChallenge.execute(request.email)
        return ResponseEntity.noContent().build()
    }
}

data class EMailVerificationRequest(val email: String) {
    override fun toString(): String = "EMailVerificationRequest(*****)"
}
