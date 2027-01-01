package com.vauthenticator.server.support

import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountMandatoryAction

const val EMAIL = "email@domain.com"

object AccountTestFixture {

    fun anAccountHolder() = AccountHolder(
        username = EMAIL,
        email = EMAIL,
        emailVerified = false,
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = null,
        phone = null,
        locale = null,
        authorities = emptySet(),
        groups = emptySet(),
        enabled = true,
        accountNonLocked = true,
        mandatoryAction = AccountMandatoryAction.NO_ACTION
    )

    fun anAccountHolderWithPhoneNumber() = anAccountHolder().copy(phone = "+39 339 2323223")
}