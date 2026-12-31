package com.vauthenticator.server.account.domain

import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId

/**
 * What a person asks for their own account from the pages of this server. Each operation is whole: done, or refused.
 *
 * Every operation throws [IdentityServerUnavailableException] when there is no answer.
 */
interface AccountFlows {

    /**
     * @throws com.vauthenticator.server.password.domain.PasswordPolicyViolation
     * @throws AccountRegistrationException when the account already exists
     */
    fun signUp(newAccount: NewAccount, clientAppId: ClientAppId)

    /** Nothing tells the caller that the email has no account. */
    fun issueResetPasswordChallenge(email: String)

    /**
     * @throws com.vauthenticator.server.ticket.domain.InvalidTicketException
     * @throws com.vauthenticator.server.password.domain.PasswordPolicyViolation
     */
    fun resetPassword(ticket: String, newPassword: String)

    /** @throws com.vauthenticator.server.ticket.domain.InvalidTicketException */
    fun verifyEmail(ticket: String)

    /**
     * Sets the new password and clears the mandatory action.
     *
     * @throws com.vauthenticator.server.password.domain.PasswordPolicyViolation
     * @throws AccountNotFoundException
     */
    fun completeMandatoryPasswordChange(username: String, newPassword: String)
}

/** What a sign-up gives: no roles nor groups. A [birthDate], [phone] or [locale] that cannot be read is left out. */
data class NewAccount(
    val email: String,
    val password: String,
    val firstName: String,
    val lastName: String,
    val birthDate: String?,
    val phone: String?,
    val locale: String?
) {
    override fun toString(): String = "NewAccount(*****)"
}
