package com.vauthenticator.identity.password.api

import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import jakarta.servlet.ServletException
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup

@ExtendWith(MockKExtension::class)
class ResetPasswordEndPointTest {

    private lateinit var mockMvc: MockMvc

    @MockK
    private lateinit var issueResetPasswordChallenge: IssueResetPasswordChallenge

    @MockK
    private lateinit var resetPassword: ResetPassword

    @BeforeEach
    fun setUp() {
        mockMvc = standaloneSetup(ResetPasswordEndPoint(ApiPermissions(), issueResetPasswordChallenge, resetPassword))
            .setControllerAdvice(ApiExceptionAdvice())
            .build()
    }

    private fun challenge() = put("/api/reset-password-challenge")
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"email":"$EMAIL"}""")

    private fun reset() = put("/api/reset-password/{ticket}", "A_TICKET")
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"newPassword":"A_NEW_PSWD"}""")

    private fun nothingIsIssued() = verify(exactly = 0) { issueResetPasswordChallenge.execute(any()) }

    @Test
    fun `when a challenge is sent`() {
        every { issueResetPasswordChallenge.execute(EMAIL) } just runs

        mockMvc.perform(challenge().principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:reset-password"))))
            .andExpect(status().isNoContent)

        verify { issueResetPasswordChallenge.execute(EMAIL) }
    }

    @Test
    fun `a challenge without the scope is forbidden`() {
        mockMvc.perform(challenge().principal(principalFor(A_CLIENT_APP_ID, EMAIL)))
            .andExpect(status().isForbidden)

        nothingIsIssued()
    }

    @Test
    fun `a challenge is unauthorized for a session user and for nobody`() {
        mockMvc.perform(challenge().principal(principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))))
            .andExpect(status().isUnauthorized)
        mockMvc.perform(challenge())
            .andExpect(status().isUnauthorized)

        nothingIsIssued()
    }

    @Test
    fun `a password is reset with the ticket only`() {
        every { resetPassword.execute("A_TICKET", "A_NEW_PSWD") } just runs

        mockMvc.perform(reset()).andExpect(status().isNoContent)

        verify { resetPassword.execute("A_TICKET", "A_NEW_PSWD") }
    }

    // unmapped, so the running server answers 500, as the authorization server does
    @Test
    fun `an invalid ticket is not mapped to a status`() {
        every { resetPassword.execute(any(), any()) } throws InvalidTicketException("not valid")

        val error = assertThrows(ServletException::class.java) { mockMvc.perform(reset()) }

        assertTrue(error.cause is InvalidTicketException)
    }

    @Test
    fun `the new password is not shown`() {
        assertFalse(ResetPasswordRequest("A_NEW_PSWD").toString().contains("A_NEW_PSWD"))
    }

    @Test
    fun `a challenge request does not show the email`() {
        assertFalse(ResetPasswordSendVerifyMailRequest(EMAIL).toString().contains(EMAIL))
    }
}
