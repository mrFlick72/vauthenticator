package com.vauthenticator.identity.role.adapter.security

import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder

class SecurityContextAdministrationTest {

    private val uut = SecurityContextAdministration()

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    private fun actingAs(caller: Authentication) {
        SecurityContextHolder.getContext().authentication = caller
    }

    @Test
    fun `an access token with the full access scope is an administrator`() {
        actingAs(m2mPrincipalFor("admin", scopes = listOf("admin:full-access")))

        assertTrue(uut.isAdministrator())
    }

    @Test
    fun `an access token for an account with the administrator role is an administrator`() {
        actingAs(principalFor("vauthenticator-management-ui", "admin@email.com", listOf(Role.adminRole().name)))

        assertTrue(uut.isAdministrator())
    }

    @Test
    fun `an access token with neither the full access scope nor the administrator role is not an administrator`() {
        actingAs(m2mPrincipalFor("A_CLIENT_APP_ID", scopes = listOf("admin:account-writer")))

        assertFalse(uut.isAdministrator())
    }

    @Test
    fun `a browser session is never an administrator even when its account has the administrator role`() {
        actingAs(principalFor("admin@email.com", listOf(Role.adminRole().name)))

        assertFalse(uut.isAdministrator())
    }

    @Test
    fun `an access token with no scope and no authorities claim is not an administrator`() {
        actingAs(principalWithClaims(mapOf("sub" to "A_CLIENT_APP_ID")))

        assertFalse(uut.isAdministrator())
    }

    @Test
    fun `no caller is not an administrator`() {
        assertFalse(uut.isAdministrator())
    }

    @Test
    fun `requiring an administrator passes for an administrator`() {
        actingAs(m2mPrincipalFor("admin", scopes = listOf("admin:full-access")))

        assertDoesNotThrow { uut.requireAdministrator() }
    }

    @Test
    fun `requiring an administrator fails for a caller that is not an administrator`() {
        actingAs(m2mPrincipalFor("A_CLIENT_APP_ID", scopes = listOf("admin:account-writer")))

        assertThrows(AdministrationRequiredException::class.java) { uut.requireAdministrator() }
    }
}
