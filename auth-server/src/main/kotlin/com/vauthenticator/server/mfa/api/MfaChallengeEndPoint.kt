package com.vauthenticator.server.mfa.api

import com.vauthenticator.server.mfa.domain.IssueMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaDeviceId
import com.vauthenticator.server.mfa.web.orNotAuthenticated
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.role.domain.PermissionValidator
import jakarta.servlet.http.HttpSession
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.*

@RestController
class MfaChallengeEndPoint(
    private val permissionValidator: PermissionValidator,
    private val issueMfaChallenge: IssueMfaChallenge
) {

    @PutMapping("/api/mfa/challenge")
    fun sendMfaChallenge(
        authentication: Authentication,
        httpSession: HttpSession,
        @RequestParam("mfa-device-id", required = false) mfaDeviceId: Optional<String>,
    ) {
        permissionValidator.validate(authentication, httpSession, Scopes.from(Scope.MFA_ALWAYS))

        orNotAuthenticated {
            mfaDeviceId.ifPresentOrElse(
                { issueMfaChallenge.issueFor(authentication.name, MfaDeviceId(it)) },
                { issueMfaChallenge.issueFor(authentication.name) }
            )
        }
    }

}