package com.vauthenticator.server.mfa.api

import com.vauthenticator.server.mfa.domain.IssueMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaDeviceId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.role.domain.PermissionValidator
import com.vauthenticator.server.support.AccountTestFixture
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.ClientAppFixture.aClientAppId
import com.vauthenticator.server.support.SecurityFixture.principalFor
import com.vauthenticator.server.web.ExceptionAdviceController
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.assertThrows
import org.springframework.security.core.AuthenticationException
import jakarta.servlet.ServletException
import com.vauthenticator.server.mfa.domain.MfaException


@ExtendWith(MockKExtension::class)
class MfaChallengeEndPointWebUsageTest {
    lateinit var mokMvc: MockMvc

    private val account = AccountTestFixture.anAccount()
    private val clientAppId = aClientAppId()
    private val aClientApp = aClientApp(clientAppId).copy(scopes = Scopes.from(Scope.MFA_ALWAYS))
    private val forbiddenClientAppId = aClientAppId()
    private val forbiddenClientApp = aClientApp(forbiddenClientAppId)

    @MockK
    private lateinit var clientApplicationRepository: ClientApplicationRepository

    @MockK
    private lateinit var issueMfaChallenge: IssueMfaChallenge

    @BeforeEach
    fun setUp() {
        val permissionValidator = PermissionValidator(clientApplicationRepository)
        val mfaChallengeEndPoint = MfaChallengeEndPoint(permissionValidator, issueMfaChallenge)
        mokMvc = standaloneSetup(mfaChallengeEndPoint)
            .setControllerAdvice(ExceptionAdviceController())
            .build()
    }

    private val principal = principalFor(account.email)

    @Test
    fun `when an mfa challenge is sent to the default mfa device`() {
        every { clientApplicationRepository.findOne(clientAppId) } returns aClientApp
        every { issueMfaChallenge.issueFor(account.email) } just runs

        mokMvc.perform(
            put("/api/mfa/challenge")
                .sessionAttr("clientId", clientAppId.content)
                .principal(principal)
        ).andExpect(status().isOk)
    }

    @Test
    fun `when an mfa challenge is sent to a specific mfa device`() {
        val mfaDeviceId = MfaDeviceId("A_WELL_DEFINED_MFA_DEVICE_ID")

        every { clientApplicationRepository.findOne(clientAppId) } returns aClientApp
        every { issueMfaChallenge.issueFor(account.email, mfaDeviceId) } just runs

        mokMvc.perform(
            put("/api/mfa/challenge")
                .sessionAttr("clientId", clientAppId.content)
                .param("mfa-device-id", "A_WELL_DEFINED_MFA_DEVICE_ID")
                .principal(principal)
        ).andExpect(status().isOk)
    }

    @Test
    fun `when an mfa challenge fails for insufficient scopes`() {
        val mfaDeviceId = MfaDeviceId("A_WELL_DEFINED_MFA_DEVICE_ID")
        every { clientApplicationRepository.findOne(forbiddenClientAppId) } returns forbiddenClientApp
        every { issueMfaChallenge.issueFor(account.email, mfaDeviceId) } just runs

        mokMvc.perform(
            put("/api/mfa/challenge")
                .sessionAttr("clientId", forbiddenClientAppId.content)
                .param("mfa-device-id", "A_WELL_DEFINED_MFA_DEVICE_ID")
                .principal(principal)
        ).andExpect(status().isForbidden)
    }

    // Spring Security answers that the caller is not authenticated only for an AuthenticationException
    @Test
    fun `when the secret of the default mfa device is not found`() {
        every { clientApplicationRepository.findOne(clientAppId) } returns aClientApp
        every { issueMfaChallenge.issueFor(account.email) } throws MfaException("No secret key found")

        val failure = assertThrows<ServletException> {
            mokMvc.perform(
                put("/api/mfa/challenge")
                    .sessionAttr("clientId", clientAppId.content)
                    .principal(principal)
            )
        }

        assertInstanceOf(AuthenticationException::class.java, failure.cause)
    }

    @Test
    fun `when the secret of a specific mfa device is not found`() {
        val mfaDeviceId = MfaDeviceId("A_WELL_DEFINED_MFA_DEVICE_ID")
        every { clientApplicationRepository.findOne(clientAppId) } returns aClientApp
        every { issueMfaChallenge.issueFor(account.email, mfaDeviceId) } throws MfaException("No secret key found")

        val failure = assertThrows<ServletException> {
            mokMvc.perform(
                put("/api/mfa/challenge")
                    .sessionAttr("clientId", clientAppId.content)
                    .param("mfa-device-id", "A_WELL_DEFINED_MFA_DEVICE_ID")
                    .principal(principal)
            )
        }

        assertInstanceOf(AuthenticationException::class.java, failure.cause)
    }
}
