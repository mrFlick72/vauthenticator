package com.vauthenticator.identity.config

import com.vauthenticator.identity.password.api.InternalPasswordEndPoint
import com.vauthenticator.identity.password.api.ResetPasswordEndPoint
import com.vauthenticator.identity.password.domain.UnknownAccountPasswordException
import com.vauthenticator.identity.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.identity.password.domain.resetpassword.ResetPassword
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import io.mockk.every
import io.mockk.mockk
import jakarta.servlet.ServletException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

private const val CHANGE =
    """{"username": "jane@example.com", "newPassword": "a-password", "context": {"ipAddress": "203.0.113.7"}}"""

class InternalApiExceptionAdviceTest {

    private val completeMandatoryPasswordChange = mockk<CompleteMandatoryPasswordChange>()
    private val resetPassword = mockk<ResetPassword>()

    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(
            InternalPasswordEndPoint(mockk(), mockk(), mockk(), completeMandatoryPasswordChange),
            ResetPasswordEndPoint(mockk(), mockk(), resetPassword)
        )
        .setControllerAdvice(InternalApiExceptionAdvice())
        .build()

    private fun changePassword() = mockMvc.perform(
        post("/internal/mandatory-password-change").contentType(MediaType.APPLICATION_JSON).content(CHANGE)
    )

    @Test
    fun `a password of no account is a refusal`() {
        every { completeMandatoryPasswordChange.execute(any(), any()) } throws
                UnknownAccountPasswordException("jane@example.com")

        changePassword()
            .andExpect(status().isUnprocessableContent)
            .andExpect(
                content().json("""{"reason": "ACCOUNT_NOT_FOUND", "message": "there is no such account"}""")
            )
    }

    @Test
    fun `any other error stays an error`() {
        every { completeMandatoryPasswordChange.execute(any(), any()) } throws IllegalStateException("broken")

        val error = assertThrows(ServletException::class.java) { changePassword() }

        assertThat(error.cause).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `the REST API keeps its statuses`() {
        every { resetPassword.execute(any(), any()) } throws InvalidTicketException("not valid")

        val error = assertThrows(ServletException::class.java) {
            mockMvc.perform(
                put("/api/reset-password/a-ticket")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"newPassword": "a-password"}""")
            )
        }

        assertThat(error.cause).isInstanceOf(InvalidTicketException::class.java)
    }
}
