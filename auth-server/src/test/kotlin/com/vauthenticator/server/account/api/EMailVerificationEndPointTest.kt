package com.vauthenticator.server.account.api

import com.fasterxml.jackson.databind.ObjectMapper
import com.vauthenticator.server.account.domain.emailverification.IssueEmailVerificationChallenge
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.role.domain.PermissionValidator
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.server.support.SecurityFixture.principalFor
import com.vauthenticator.server.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.server.web.ExceptionAdviceController
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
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

    private val objectMapper = ObjectMapper()

    private lateinit var mockMvc: MockMvc

    @MockK
    private lateinit var issueEmailVerificationChallenge: IssueEmailVerificationChallenge

    @MockK
    private lateinit var clientApplicationRepository: ClientApplicationRepository

    private val principal = principalFor(
        A_CLIENT_APP_ID,
        EMAIL,
        emptyList(),
        listOf(Scope.MAIL_VERIFY.content)
    )

    @BeforeEach
    fun setUp() {
        mockMvc = standaloneSetup(
            EMailVerificationEndPoint(
                PermissionValidator(clientApplicationRepository),
                issueEmailVerificationChallenge
            )
        ).setControllerAdvice(ExceptionAdviceController()).build()
    }

    @Test
    fun `when the verification challenge is sent`() {
        every { issueEmailVerificationChallenge.issueFor(EMAIL) } just runs

        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(EMailVerificationRequest(EMAIL)))
                .principal(principal)
        )
            .andExpect(status().isNoContent)

        verify { issueEmailVerificationChallenge.issueFor(EMAIL) }
    }

    @Test
    fun `when the request body is missing`() {
        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principal)
        )
            .andExpect(status().isBadRequest)

        verify(exactly = 0) { issueEmailVerificationChallenge.issueFor(any()) }
    }

    @Test
    fun `when the email field is missing`() {
        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(emptyMap<String, String>()))
                .principal(principal)
        )
            .andExpect(status().isBadRequest)

        verify(exactly = 0) { issueEmailVerificationChallenge.issueFor(any()) }
    }

    @Test
    fun `when the principal does not have the mail verify scope`() {
        val principalWithoutScope = principalFor(
            A_CLIENT_APP_ID,
            EMAIL,
            emptyList(),
            emptyList()
        )

        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(EMailVerificationRequest(EMAIL)))
                .principal(principalWithoutScope)
        )
            .andExpect(status().isForbidden)

        verify(exactly = 0) { issueEmailVerificationChallenge.issueFor(any()) }
    }

    @Test
    fun `when there is no principal`() {
        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(EMailVerificationRequest(EMAIL)))
        )
            .andExpect(status().isUnauthorized)
            .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))

        verify(exactly = 0) { issueEmailVerificationChallenge.issueFor(any()) }
    }

    @Test
    fun `when the principal is a session user, even an admin`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))

        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(EMailVerificationRequest(EMAIL)))
                .principal(sessionUser)
        )
            .andExpect(status().isUnauthorized)

        verify(exactly = 0) { issueEmailVerificationChallenge.issueFor(any()) }
    }

    @Test
    fun `when the verification challenge is sent with admin full access scope`() {
        every { issueEmailVerificationChallenge.issueFor(EMAIL) } just runs

        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(EMailVerificationRequest(EMAIL)))
                .principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf(Scope.ADMIN_FULL_ACCESS.content)))
        )
            .andExpect(status().isNoContent)

        verify { issueEmailVerificationChallenge.issueFor(EMAIL) }
    }

    @Test
    fun `when the verification challenge is sent with admin role`() {
        every { issueEmailVerificationChallenge.issueFor(EMAIL) } just runs

        mockMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(EMailVerificationRequest(EMAIL)))
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL, listOf(VAUTHENTICATOR_ADMIN), emptyList()))
        )
            .andExpect(status().isNoContent)

        verify { issueEmailVerificationChallenge.issueFor(EMAIL) }
    }
}
