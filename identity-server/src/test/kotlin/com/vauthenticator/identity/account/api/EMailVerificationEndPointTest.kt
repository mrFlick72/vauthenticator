package com.vauthenticator.identity.account.api

import com.vauthenticator.identity.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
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
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup

private const val ENDPOINT = "/api/verify-challenge"

@ExtendWith(MockKExtension::class)
class EMailVerificationEndPointTest {

    private lateinit var mockMvc: MockMvc

    @MockK
    private lateinit var issueEmailVerificationChallenge: IssueEmailVerificationChallenge

    private val principal = principalFor(A_CLIENT_APP_ID, EMAIL, scopes = listOf("admin:email-verify"))

    @BeforeEach
    fun setUp() {
        mockMvc = standaloneSetup(EMailVerificationEndPoint(ApiPermissions(), issueEmailVerificationChallenge))
            .setControllerAdvice(ApiExceptionAdvice())
            .build()
    }

    private fun challenge(body: String? = """{"email":"$EMAIL"}""") =
        put(ENDPOINT).contentType(MediaType.APPLICATION_JSON).apply { body?.let { content(it) } }

    private fun nothingIsIssued() = verify(exactly = 0) { issueEmailVerificationChallenge.execute(any()) }

    @Test
    fun `when the verification challenge is sent`() {
        every { issueEmailVerificationChallenge.execute(EMAIL) } just runs

        mockMvc.perform(challenge().principal(principal)).andExpect(status().isNoContent)

        verify { issueEmailVerificationChallenge.execute(EMAIL) }
    }

    @Test
    fun `when the request body is missing`() {
        mockMvc.perform(challenge(null).principal(principal)).andExpect(status().isBadRequest)

        nothingIsIssued()
    }

    @Test
    fun `when the email field is missing`() {
        mockMvc.perform(challenge("{}").principal(principal)).andExpect(status().isBadRequest)

        nothingIsIssued()
    }

    @Test
    fun `when the principal does not have the mail verify scope`() {
        mockMvc.perform(challenge().principal(principalFor(A_CLIENT_APP_ID, EMAIL)))
            .andExpect(status().isForbidden)

        nothingIsIssued()
    }

    @Test
    fun `when there is no principal`() {
        mockMvc.perform(challenge())
            .andExpect(status().isUnauthorized)
            .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))

        nothingIsIssued()
    }

    @Test
    fun `when the principal is a session user, even an admin`() {
        mockMvc.perform(challenge().principal(principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))))
            .andExpect(status().isUnauthorized)

        nothingIsIssued()
    }

    @Test
    fun `when the verification challenge is sent with admin full access scope or role`() {
        every { issueEmailVerificationChallenge.execute(EMAIL) } just runs

        mockMvc.perform(challenge().principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:full-access"))))
            .andExpect(status().isNoContent)
        mockMvc.perform(challenge().principal(principalFor(A_CLIENT_APP_ID, EMAIL, listOf(VAUTHENTICATOR_ADMIN))))
            .andExpect(status().isNoContent)
    }

    @Test
    fun `a challenge request does not show the email`() {
        assertFalse(EMailVerificationRequest(EMAIL).toString().contains(EMAIL))
    }
}
