package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.account.domain.emailverification.VerifyEMailChallenge
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.mfa.domain.MfaAssociationFailureException
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.api.ResetPasswordRequest
import com.vauthenticator.server.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.server.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.server.password.domain.resetpassword.ResetAccountPassword
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import com.vauthenticator.server.ticket.domain.TicketId

/**
 * The account flows on this server's own accounts. A failure of its own, such as a database that does not answer,
 * leaves as it is, not as an `IdentityServerUnavailableException`.
 */
class LocalAccountFlows(
    private val signUpUse: SignUpUse,
    private val issueResetPasswordChallenge: IssueResetPasswordChallenge,
    private val resetAccountPassword: ResetAccountPassword,
    private val verifyEMailChallenge: VerifyEMailChallenge,
    private val completeMandatoryPasswordChange: CompleteMandatoryPasswordChange
) : AccountFlows {

    override fun signUp(newAccount: NewAccount, clientAppId: ClientAppId) =
        signUpUse.execute(clientAppId, accountOf(newAccount))

    override fun issueResetPasswordChallenge(email: String) =
        issueResetPasswordChallenge.issueFor(email)

    override fun resetPassword(ticket: String, newPassword: String) =
        resetAccountPassword.resetPasswordFromMailChallenge(TicketId(ticket), ResetPasswordRequest(newPassword))

    override fun verifyEmail(ticket: String) =
        try {
            verifyEMailChallenge.verifyMail(ticket)
        } catch (e: MfaAssociationFailureException) {
            throw InvalidTicketException(e.message.orEmpty())
        }

    override fun completeMandatoryPasswordChange(username: String, newPassword: String) =
        completeMandatoryPasswordChange.execute(username, newPassword)

    // locked and disabled until the email is verified
    private fun accountOf(newAccount: NewAccount) = Account(
        accountNonExpired = true,
        accountNonLocked = false,
        credentialsNonExpired = true,
        enabled = false,
        emailVerified = false,
        username = newAccount.email,
        password = newAccount.password,
        firstName = newAccount.firstName,
        lastName = newAccount.lastName,
        email = newAccount.email,
        authorities = emptySet(),
        groups = emptySet(),
        birthDate = Date.isoDateFor(newAccount.birthDate.orEmpty()),
        phone = Phone.phoneFor(newAccount.phone.orEmpty()),
        locale = UserLocale.localeFrom(newAccount.locale.orEmpty()),
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )
}
