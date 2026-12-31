package com.vauthenticator.server.password.domain.changepassword

import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.AccountRepository
import java.security.Principal

/** A new password set because the account had to: the mandatory action is cleared with it. */
class CompleteMandatoryPasswordChange(
    private val changePassword: ChangePassword,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration
) {
    fun execute(username: String, newPassword: String) {
        changePassword.resetPasswordFor(Principal { username }, ChangePasswordRequest(newPassword))
        accountRepository.accountFor(username)?.let {
            val updated = it.copy(mandatoryAction = AccountMandatoryAction.NO_ACTION)
            accountAdministration.checkSave(it, updated)
            accountRepository.save(updated)
        }
    }
}
