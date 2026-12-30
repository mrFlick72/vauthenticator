package com.vauthenticator.identity.password.domain.changepassword

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock

/** A new password set because the account had to: the mandatory action is cleared with it. */
class CompleteMandatoryPasswordChange(
    private val passwordPolicy: PasswordPolicy,
    private val passwordHasher: PasswordHasher,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val accountPasswords: AccountPasswords,
    private val passwordHistoryRepository: PasswordHistoryRepository,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val clock: Clock
) {
    fun execute(username: String, newPassword: String) {
        passwordPolicy.accept(username, newPassword)
        val account = accountRepository.accountFor(username)
            ?: throw AccountNotFoundException("account not found")
        val hash = passwordHasher.hash(newPassword)
        accountAdministration.checkSave(account, account)
        accountPasswords.completeMandatoryChange(account.username, hash)
        passwordHistoryRepository.store(account.username, Password(hash))
        eventsDispatcher.dispatch(ChangePasswordEvent(account.username, "", clock.instant()))
    }
}
