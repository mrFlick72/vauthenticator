package com.vauthenticator.server.events

import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.mfa.domain.IssuedMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaMethod
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.authentication.event.AuthenticationSuccessEvent
import java.time.Instant

object EventFixture {
    val vauthenticatorAuthEvent = VAuthenticatorAuthEvent(
        Email("anemail@domain.com"),
        ClientAppId(A_CLIENT_APP_ID),
        Instant.now(),
        AuthenticationSuccessEvent(UsernamePasswordAuthenticationToken("anemail@domain.com", "*******"))
    )

    fun anMfaChallengeIssuedEvent(
        userName: String = "anemail@domain.com",
        clientAppId: ClientAppId = ClientAppId(A_CLIENT_APP_ID)
    ) = MfaChallengeIssuedEvent(
        Email(userName),
        clientAppId,
        Instant.now(),
        IssuedMfaChallenge(
            anAccountHolder(), MfaMethod.SMS_MFA_METHOD, "+39 333 1234567", "987654", Instant.now()
        )
    )
}
