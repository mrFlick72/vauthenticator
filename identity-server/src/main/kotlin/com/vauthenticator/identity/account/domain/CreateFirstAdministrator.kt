package com.vauthenticator.identity.account.domain

import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.identity.account.domain.signup.SignedUpAccount
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock

// the client app the authorization server's setup names for this sign-up
private const val ADMIN_CLIENT_APP_ID = "admin"

/** The first Administrator of a tenant; its email is also its username. */
data class AdminAccount(
    val email: String,
    val password: String,
    val firstName: String,
    val lastName: String,
    val birthDate: Date?,
    val phone: Phone?,
    val locale: UserLocale?
) {
    override fun toString(): String = "AdminAccount(*****)"
}

/**
 * Creates the default roles and the first Administrator, whose email needs no verification. A signup never names
 * roles, so it cannot do this. The account is given here, not to [execute]: no caller can have another one created.
 */
class CreateFirstAdministrator(
    private val adminAccount: AdminAccount,
    private val roleRepository: RoleRepository,
    private val passwordPolicy: PasswordPolicy,
    private val passwordHasher: PasswordHasher,
    private val passwordHistoryRepository: PasswordHistoryRepository,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val clock: Clock
) {
    fun execute() {
        val userRole = Role(Role.defaultRole().name, "Generic user role")
        val adminRole = Role(Role.adminRole().name, "VAuthenticator admin role")
        // before the account, which refers to them
        roleRepository.save(userRole)
        roleRepository.save(adminRole)

        passwordPolicy.accept(adminAccount.email, adminAccount.password)
        val hash = passwordHasher.hash(adminAccount.password)
        val account = accountWith(setOf(userRole.name, adminRole.name))
        accountAdministration.checkCreate(account)
        accountRepository.create(account, hash)
        passwordHistoryRepository.store(account.username, Password(hash))

        eventsDispatcher.dispatch(
            SignUpEvent(account.username, ADMIN_CLIENT_APP_ID, clock.instant(), SignedUpAccount(account.profile()))
        )
    }

    private fun accountWith(roles: Set<String>) = Account(
        accountNonExpired = true,
        accountNonLocked = true,
        credentialsNonExpired = true,
        enabled = true,
        emailVerified = true,
        username = adminAccount.email,
        email = adminAccount.email,
        firstName = adminAccount.firstName,
        lastName = adminAccount.lastName,
        authorities = roles,
        groups = emptySet(),
        birthDate = adminAccount.birthDate,
        phone = adminAccount.phone,
        locale = adminAccount.locale,
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )
}
