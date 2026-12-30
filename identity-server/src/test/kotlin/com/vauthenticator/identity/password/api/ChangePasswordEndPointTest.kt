package com.vauthenticator.identity.password.api

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.password.domain.UnknownAccountPasswordException
import com.vauthenticator.identity.password.domain.changepassword.ChangePassword
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType
import org.springframework.security.core.Authentication
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup

private const val NEW_PASSWORD = "it is a new password"

@ExtendWith(MockKExtension::class)
class ChangePasswordEndPointTest {

    private lateinit var mockMvc: MockMvc

    @MockK
    private lateinit var changePassword: ChangePassword

    private val principal = principalFor(A_CLIENT_APP_ID, EMAIL, scopes = listOf("admin:change-password"))

    @BeforeEach
    fun setUp() {
        mockMvc = standaloneSetup(ChangePasswordEndPoint(ApiPermissions(), changePassword))
            .setControllerAdvice(ApiExceptionAdvice())
            .build()
    }

    private fun change(principal: Authentication) = put("/api/accounts/password")
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"pwd":"$NEW_PASSWORD"}""")
        .principal(principal)

    private fun nothingChanges() = verify(exactly = 0) { changePassword.execute(any(), any()) }

    // the account holder is named by user_name, not by sub
    @Test
    fun `when a change password attempt is executed`() {
        every { changePassword.execute(EMAIL, NEW_PASSWORD) } just runs
        val withAnotherSubject = principalWithClaims(
            mapOf(
                "sub" to "another-subject",
                "user_name" to EMAIL,
                "aud" to A_CLIENT_APP_ID,
                "scope" to listOf("admin:change-password")
            )
        )

        mockMvc.perform(change(withAnotherSubject)).andExpect(status().isNoContent)

        verify { changePassword.execute(EMAIL, NEW_PASSWORD) }
    }

    @Test
    fun `an account that is not found, or a refused password, is a server error`() {
        listOf(
            AccountNotFoundException(""),
            UnknownAccountPasswordException(""),
            PasswordPolicyViolation("")
        ).forEach {
            every { changePassword.execute(EMAIL, NEW_PASSWORD) } throws it

            mockMvc.perform(change(principal)).andExpect(status().isInternalServerError)
        }
    }

    @Test
    fun `when a change password attempt is executed with admin full access scope`() {
        every { changePassword.execute(EMAIL, NEW_PASSWORD) } just runs

        mockMvc.perform(change(principalFor(A_CLIENT_APP_ID, EMAIL, scopes = listOf("admin:full-access"))))
            .andExpect(status().isNoContent)
    }

    @Test
    fun `when a change password attempt fails for insufficient scope`() {
        mockMvc.perform(change(principalFor(A_CLIENT_APP_ID, EMAIL, scopes = listOf("admin:reset-password"))))
            .andExpect(status().isForbidden)

        nothingChanges()
    }

    @Test
    fun `when a change password attempt is unauthorized for a session user`() {
        mockMvc.perform(change(principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))))
            .andExpect(status().isUnauthorized)

        nothingChanges()
    }

    @Test
    fun `a client app has no password to change`() {
        mockMvc.perform(change(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:change-password"))))
            .andExpect(status().isUnauthorized)

        nothingChanges()
    }

    @Test
    fun `a token whose user_name is its aud names no account holder`() {
        mockMvc.perform(change(principalFor(A_CLIENT_APP_ID, A_CLIENT_APP_ID, scopes = listOf("admin:change-password"))))
            .andExpect(status().isForbidden)

        nothingChanges()
    }

    @Test
    fun `the new password is not shown`() {
        assertFalse(ChangePasswordRequestRepresentation(NEW_PASSWORD).toString().contains(NEW_PASSWORD))
    }
}
