package com.vauthenticator.identity.config

import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

class ApiExceptionAdviceTest {

    @RestController
    class ThrowingEndPoint {
        @GetMapping("/no-token")
        fun noToken(): Unit = throw JwtAuthenticationRequiredException("a bearer JWT is required")

        @GetMapping("/no-scope")
        fun noScope(): Unit = throw InsufficientScopeException("the scope is missing")

        @GetMapping("/no-administrator")
        fun noAdministrator(): Unit = throw AdministrationRequiredException("only an administrator")

        @GetMapping("/no-account-holder")
        fun noAccountHolder(): Unit = throw NotAnAccountHolderException("no account holder")
    }

    private val mockMvc = standaloneSetup(ThrowingEndPoint()).setControllerAdvice(ApiExceptionAdvice()).build()

    @Test
    fun `a caller without a bearer JWT is told to bring one`() {
        mockMvc.perform(get("/no-token"))
            .andExpect(status().isUnauthorized)
            .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
    }

    @Test
    fun `a missing scope is forbidden`() {
        mockMvc.perform(get("/no-scope")).andExpect(status().isForbidden)
    }

    @Test
    fun `a caller that must be an Administrator is forbidden`() {
        mockMvc.perform(get("/no-administrator")).andExpect(status().isForbidden)
    }

    @Test
    fun `a caller that must be an account holder is forbidden`() {
        mockMvc.perform(get("/no-account-holder")).andExpect(status().isForbidden)
    }
}
