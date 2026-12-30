package com.vauthenticator.identity.account.api

import com.vauthenticator.identity.account.api.AdminApiAccountApiConverter.fromDomainToAccountAdminApiRepresentation
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.support.AccountFixture.anAccount
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class AdminApiAccountApiConverterTest {

    @Test
    fun whenAccountViewIsForAdmin() {
        val anAccount = anAccount(setOf(Role(VAUTHENTICATOR_ADMIN, "A ROLE DESCRIPTION")))
        val accountApiRepresentation = fromDomainToAccountAdminApiRepresentation(anAccount)
        assertEquals(
            AdminApiAccountApiRepresentation(accountLocked = true, enabled = true, email = "email@domain.com", authorities = setOf(VAUTHENTICATOR_ADMIN), firstName = "A First Name", lastName = "A Last Name"), accountApiRepresentation)
    }
}
