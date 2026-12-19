package com.vauthenticator.server.account.api

import com.vauthenticator.server.account.api.AdminApiAccountApiConverter.fromDomainToAccountAdminApiRepresentation
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.config.adminRole
import com.vauthenticator.server.role.domain.Role
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority

internal class AdminApiAccountApiConverterTest {

    @Test
    fun whenAccountViewIsForAdmin() {
        val anAccount = anAccount(setOf(Role(adminRole, "A ROLE DESCRIPTION")))
        UsernamePasswordAuthenticationToken(mockk(), mockk(), listOf(SimpleGrantedAuthority(
            adminRole
        )))
        val accountApiRepresentation = fromDomainToAccountAdminApiRepresentation(anAccount)
        assertEquals(
            AdminApiAccountApiRepresentation(accountLocked = true, enabled = true, email = "email@domain.com", authorities = setOf(
                adminRole
            ), firstName = "A First Name", lastName = "A Last Name"), accountApiRepresentation)
    }

    @Test
    fun `the account holder's values are the ones the events carry`() {
        val anAccount = anAccount().copy(
            birthDate = Date.isoDateFor("1990-01-01"),
            phone = Phone.phoneFor("+39 333 1234567"),
            locale = UserLocale.localeFrom("it-IT")
        )

        val representation = fromDomainToAccountAdminApiRepresentation(anAccount)

        assertEquals("1990-01-01", representation.birthDate)
        assertEquals("+39 333 1234567", representation.phone)
        assertEquals("it-IT", representation.locale)
    }
}