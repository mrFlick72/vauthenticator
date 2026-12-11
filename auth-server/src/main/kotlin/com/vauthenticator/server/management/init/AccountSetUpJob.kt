package com.vauthenticator.server.management.init

import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.role.domain.Role
import com.vauthenticator.server.role.domain.RoleRepository

/** The first Administrator the tenant setup creates; its email is also its username. */
data class AdminAccount(
    val email: String,
    val password: String,
    val firstName: String,
    val lastName: String,
    val birthDate: Date?,
    val phone: Phone?,
    val locale: UserLocale?
)

class AccountSetUpJob(
    private val roleRepository: RoleRepository,
    private val signUpUse: SignUpUse,
    private val adminAccount: AdminAccount
) {
    fun execute() {
        val userRole = Role("ROLE_USER", "Generic user role")
        val adminRole = Role("VAUTHENTICATOR_ADMIN", "VAuthenticator admin role")
        val account = Account(
            accountNonExpired = true,
            accountNonLocked = true,
            credentialsNonExpired = true,
            enabled = true,
            username = adminAccount.email,
            password = adminAccount.password,
            authorities = setOf(userRole.name, adminRole.name),
            groups = setOf(),
            email = adminAccount.email,
            emailVerified = true,
            firstName = adminAccount.firstName,
            lastName = adminAccount.lastName,
            birthDate = adminAccount.birthDate,
            phone = adminAccount.phone,
            locale = adminAccount.locale,
            mandatoryAction = AccountMandatoryAction.NO_ACTION
        )

        roleRepository.save(userRole)
        roleRepository.save(adminRole)

        signUpUse.execute(ClientAppId("admin"), account)
    }

}
