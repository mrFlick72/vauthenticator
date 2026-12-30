package com.vauthenticator.identity.support

import com.vauthenticator.identity.account.domain.*
import com.vauthenticator.identity.role.domain.Role

const val A_PASSWORD_HASH = "{bcrypt}a-password-hash"

object AccountFixture {

    fun anAccount() = Account(
        enabled = true,
        username = EMAIL,
        authorities = emptySet(),
        groups = emptySet(),
        email = EMAIL,
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = Date.empty(),
        phone = Phone.empty(),
        locale = UserLocale.empty(),
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )

    fun anAccount(roles: Set<Role>) = anAccount().copy(authorities = roles.map { it.name }.toSet())
}
