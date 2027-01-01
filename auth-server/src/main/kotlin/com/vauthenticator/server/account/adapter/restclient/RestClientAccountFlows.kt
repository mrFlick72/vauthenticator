package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.account.domain.AccountRegistrationException
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.PasswordPolicyViolation
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import org.springframework.http.HttpStatus

private typealias Refusal = Pair<String, (String) -> RuntimeException>

private val PASSWORD_POLICY: Refusal = "PASSWORD_POLICY" to ::PasswordPolicyViolation
private val ACCOUNT_EXISTS: Refusal = "ACCOUNT_EXISTS" to { AccountRegistrationException(it) }
private val INVALID_TICKET: Refusal = "INVALID_TICKET" to ::InvalidTicketException
private val ACCOUNT_NOT_FOUND: Refusal = "ACCOUNT_NOT_FOUND" to ::AccountNotFoundException

class RestClientAccountFlows(private val identityServer: IdentityServerClient) : AccountFlows {

    override fun signUp(newAccount: NewAccount, clientAppId: ClientAppId) = identityServer.tell(
        "signup",
        mapOf(
            "email" to newAccount.email,
            "password" to newAccount.password,
            "firstName" to newAccount.firstName,
            "lastName" to newAccount.lastName,
            "birthDate" to newAccount.birthDate,
            "phone" to newAccount.phone,
            "locale" to newAccount.locale,
            "clientAppId" to clientAppId.content,
            "context" to currentContext()
        ),
        HttpStatus.CREATED,
        mapOf(PASSWORD_POLICY, ACCOUNT_EXISTS)
    )

    override fun issueResetPasswordChallenge(email: String) =
        tell("reset-password-challenge", "email" to email)

    override fun resetPassword(ticket: String, newPassword: String) = tell(
        "password-reset", "ticket" to ticket, "newPassword" to newPassword,
        refusals = mapOf(PASSWORD_POLICY, INVALID_TICKET, ACCOUNT_NOT_FOUND)
    )

    override fun verifyEmail(ticket: String) =
        tell("email-verification", "ticket" to ticket, refusals = mapOf(INVALID_TICKET))

    override fun completeMandatoryPasswordChange(username: String, newPassword: String) = tell(
        "mandatory-password-change", "username" to username, "newPassword" to newPassword,
        refusals = mapOf(PASSWORD_POLICY, ACCOUNT_NOT_FOUND)
    )

    private fun tell(
        operation: String,
        vararg request: Pair<String, String>,
        refusals: Map<String, (String) -> RuntimeException> = emptyMap()
    ) = identityServer.tell(
        operation, mapOf(*request, "context" to currentContext()), HttpStatus.NO_CONTENT, refusals
    )
}
