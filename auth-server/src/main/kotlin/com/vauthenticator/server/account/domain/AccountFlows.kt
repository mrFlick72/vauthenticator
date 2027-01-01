package com.vauthenticator.server.account.domain

import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId

/**
 * What a person asks for their own account from the pages of this server. Each operation is whole: done, or refused.
 *
 * Every operation throws [IdentityServerUnavailableException] when there is no answer.
 */
interface AccountFlows {

    /**
     * @throws PasswordPolicyViolation
     * @throws AccountRegistrationException when the account already exists
     */
    fun signUp(newAccount: NewAccount, clientAppId: ClientAppId)

    /** Nothing tells the caller that the email has no account. */
    fun issueResetPasswordChallenge(email: String)

    /**
     * @throws com.vauthenticator.server.ticket.domain.InvalidTicketException
     * @throws PasswordPolicyViolation
     */
    fun resetPassword(ticket: String, newPassword: String)

    /** @throws com.vauthenticator.server.ticket.domain.InvalidTicketException */
    fun verifyEmail(ticket: String)

    /**
     * Sets the new password and clears the mandatory action.
     *
     * @throws PasswordPolicyViolation
     * @throws AccountNotFoundException
     */
    fun completeMandatoryPasswordChange(username: String, newPassword: String)
}

class PasswordPolicyViolation(message: String) : RuntimeException(message)

class AccountRegistrationException(message: String) : RuntimeException(message)

class AccountNotFoundException(message: String) : RuntimeException(message)

/**
 * What a sign-up gives: no roles nor groups. A [birthDate], [phone] or [locale] that cannot be read is left out.
 *
 * @throws InvalidAccountValueException for a value no account can have
 */
data class NewAccount(
    val email: String,
    val password: String,
    val firstName: String,
    val lastName: String,
    val birthDate: String?,
    val phone: String?,
    val locale: String?
) {
    init {
        // the lengths of the identity server's columns
        check("email", email, 255)
        if (email.isEmpty()) throw InvalidAccountValueException("email")
        check("firstName", firstName, 255)
        check("lastName", lastName, 255)
        check("phone", phone?.let { Phone.phoneFor(it) }?.formattedPhone(), 30)
        check("locale", locale?.let { UserLocale.localeFrom(it) }?.formattedLocale(), 10)
    }

    private fun check(name: String, value: String?, maxLength: Int) {
        if (value != null && !value.canBeStored(maxLength)) throw InvalidAccountValueException(name)
    }

    override fun toString(): String = "NewAccount(*****)"
}

/** PostgreSQL stores no NUL character, and counts a length in code points. */
fun String.canBeStored(maxLength: Int = Int.MAX_VALUE): Boolean =
    '\u0000' !in this && codePointCount(0, length) <= maxLength

class InvalidAccountValueException(name: String) : RuntimeException("no account can have this $name")
