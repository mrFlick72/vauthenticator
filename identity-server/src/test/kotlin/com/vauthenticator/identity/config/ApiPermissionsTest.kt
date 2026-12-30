package com.vauthenticator.identity.config

import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

private const val A_SCOPE = "admin:role-reader"

class ApiPermissionsTest {

    private val uut = ApiPermissions()

    @Test
    fun `no authentication is refused`() {
        assertThrows(JwtAuthenticationRequiredException::class.java) { uut.validate(null, A_SCOPE) }
    }

    @Test
    fun `a browser session is refused even when its account has the administrator role`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))

        assertThrows(JwtAuthenticationRequiredException::class.java) { uut.validate(sessionUser, A_SCOPE) }
    }

    @Test
    fun `an access token without the scope is refused`() {
        val token = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:role-writer"))

        assertThrows(InsufficientScopeException::class.java) { uut.validate(token, A_SCOPE) }
    }

    @Test
    fun `an access token with no scope claim is refused`() {
        val token = principalWithClaims(mapOf("aud" to A_CLIENT_APP_ID))

        assertThrows(InsufficientScopeException::class.java) { uut.validate(token, A_SCOPE) }
    }

    @Test
    fun `an access token with the scope is accepted and returned`() {
        val token = m2mPrincipalFor(A_CLIENT_APP_ID, listOf(A_SCOPE))

        assertSame(token, uut.validate(token, A_SCOPE))
    }

    @Test
    fun `the full access scope is enough`() {
        val token = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:full-access"))

        assertSame(token, uut.validate(token, A_SCOPE))
    }

    @Test
    fun `the administrator role among the authorities is enough`() {
        val token = principalFor(A_CLIENT_APP_ID, EMAIL, listOf(VAUTHENTICATOR_ADMIN))

        assertSame(token, uut.validate(token, A_SCOPE))
    }
}
