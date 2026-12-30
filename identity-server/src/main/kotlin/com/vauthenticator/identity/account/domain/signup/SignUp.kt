package com.vauthenticator.identity.account.domain.signup

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.UserLocale
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock

/** What an account holder says about themselves to get an account: never its roles or groups. */
data class NewAccount(
    val email: String,
    val password: String,
    val firstName: String,
    val lastName: String,
    val birthDate: Date?,
    val phone: Phone?,
    val locale: UserLocale?
) {
    override fun toString(): String = "NewAccount(*****)"
}

/** The account has the default role only, and stays locked until its email is verified. */
class SignUp(
    private val passwordPolicy: PasswordPolicy,
    private val passwordHasher: PasswordHasher,
    private val passwordHistoryRepository: PasswordHistoryRepository,
    private val accountRepository: AccountRepository,
    private val liveAccountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val clock: Clock
) {
    fun execute(clientAppId: String, newAccount: NewAccount) {
        // before the policy; two signups at once are still told apart by the create
        liveAccountRepository.accountFor(newAccount.email)
            ?.let { throw AccountRegistrationException("the account already exists") }
        passwordPolicy.accept(newAccount.email, newAccount.password)
        val hash = passwordHasher.hash(newAccount.password)
        val account = accountFor(newAccount)
        accountAdministration.checkCreate(account)
        accountRepository.create(account, hash)
        passwordHistoryRepository.store(account.username, Password(hash))

        eventsDispatcher.dispatch(
            SignUpEvent(account.username, clientAppId, clock.instant(), SignedUpAccount(account.profile()))
        )
    }

    private fun accountFor(newAccount: NewAccount) = Account(
        accountNonExpired = true,
        accountNonLocked = false,
        credentialsNonExpired = true,
        enabled = false,
        emailVerified = false,
        username = newAccount.email,
        email = newAccount.email,
        firstName = newAccount.firstName,
        lastName = newAccount.lastName,
        authorities = setOf(Role.defaultRole().name),
        groups = emptySet(),
        birthDate = newAccount.birthDate,
        phone = newAccount.phone,
        locale = newAccount.locale,
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )
}
