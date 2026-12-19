package com.vauthenticator.communication.api

import com.vauthenticator.communication.welcome.domain.AccountNotFoundException
import com.vauthenticator.communication.welcome.domain.WelcomeResend
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class WelcomeEndPointTest {

    private val welcomeResend = mockk<WelcomeResend>()
    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(WelcomeEndPoint(welcomeResend, TemplatePermissions()))
            .setControllerAdvice(TemplateApiExceptionAdvice()).build()
    }

    private fun jwt(scopes: List<String>) = JwtAuthenticationToken(
        Jwt.withTokenValue("a-token").header("alg", "none").claim("scope", scopes).build()
    )

    private fun welcome() = put("/api/sign-up/welcome")
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"email":"jane@example.com"}""")

    @Test
    fun `the welcome email is sent again with the welcome scope`() {
        every { welcomeResend.resendTo("jane@example.com") } just runs

        mockMvc.perform(welcome().principal(jwt(listOf(WELCOME)))).andExpect(status().isNoContent)

        verify { welcomeResend.resendTo("jane@example.com") }
    }

    @Test
    fun `an unknown account is not found`() {
        every { welcomeResend.resendTo("jane@example.com") } throws AccountNotFoundException("no account with this email")

        mockMvc.perform(welcome().principal(jwt(listOf(WELCOME)))).andExpect(status().isNotFound)
    }

    @Test
    fun `without the welcome scope it is forbidden`() {
        mockMvc.perform(welcome().principal(jwt(listOf(EMAIL_TEMPLATE_READER)))).andExpect(status().isForbidden)

        verify(exactly = 0) { welcomeResend.resendTo(any()) }
    }

    @Test
    fun `no bearer JWT, even a session administrator, is unauthorized`() {
        val sessionAdmin = UsernamePasswordAuthenticationToken(
            "admin", null, listOf(SimpleGrantedAuthority("VAUTHENTICATOR_ADMIN"))
        )

        mockMvc.perform(welcome().principal(sessionAdmin)).andExpect(status().isUnauthorized)
        mockMvc.perform(welcome()).andExpect(status().isUnauthorized)

        verify(exactly = 0) { welcomeResend.resendTo(any()) }
    }
}
