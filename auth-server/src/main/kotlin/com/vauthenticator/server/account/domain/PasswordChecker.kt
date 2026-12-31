package com.vauthenticator.server.account.domain

import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId

enum class RefusalReason { BAD_CREDENTIALS, LOCKED, DISABLED, ACCOUNT_EXPIRED, CREDENTIALS_EXPIRED }

sealed interface PasswordCheck {
    data class Proven(val account: AccountHolder) : PasswordCheck
    data class Refused(val reason: RefusalReason) : PasswordCheck
}

interface PasswordChecker {
    /**
     * The Password Check of a login. It also counts: a wrong password is one of the Consecutive Failed Logins, and a
     * proven one ends them, so a login asks exactly once. An unknown username is refused as a wrong password.
     *
     * @param clientAppId the client app the login is for, null when it has none
     * @throws IdentityServerUnavailableException when there is no answer
     */
    fun check(username: String, password: String, clientAppId: ClientAppId?): PasswordCheck
}
