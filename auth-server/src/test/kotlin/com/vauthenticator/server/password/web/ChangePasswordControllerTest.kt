package com.vauthenticator.server.password.web

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.login.workflow.LoginWorkflowEngine
import com.vauthenticator.server.password.domain.PasswordPolicyViolation
import com.vauthenticator.server.password.domain.changepassword.ChangePasswordFailureEvent
import com.vauthenticator.server.password.domain.changepassword.ChangePasswordLoginWorkflowHandler
import com.vauthenticator.server.password.domain.changepassword.ChangePasswordSuccessEvent
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.SecurityFixture.principalFor
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.context.ApplicationEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.web.authentication.AuthenticationFailureHandler

@ExtendWith(MockKExtension::class)
class ChangePasswordControllerTest {

    @MockK
    lateinit var accountFlows: AccountFlows

    @RelaxedMockK
    lateinit var publisher: ApplicationEventPublisher

    @RelaxedMockK
    lateinit var loginWorkflowEngine: LoginWorkflowEngine

    @MockK
    lateinit var handler: ChangePasswordLoginWorkflowHandler

    @RelaxedMockK
    lateinit var failureHandler: AuthenticationFailureHandler

    private lateinit var uut: ChangePasswordController

    private val authentication = principalFor(EMAIL)
    private val request = MockHttpServletRequest()
    private val response = MockHttpServletResponse()

    @BeforeEach
    fun setUp() {
        uut = ChangePasswordController(
            mockk(), accountFlows, publisher, loginWorkflowEngine, handler, failureHandler
        )
    }

    @Test
    fun `the new password and the cleared action are one call`() {
        every { accountFlows.completeMandatoryPasswordChange(EMAIL, "A_NEW_PASSWORD") } just runs

        uut.resetPassword("A_NEW_PASSWORD", authentication, request, response)

        verifyOrder {
            accountFlows.completeMandatoryPasswordChange(EMAIL, "A_NEW_PASSWORD")
            publisher.publishEvent(ofType<ChangePasswordSuccessEvent>())
            loginWorkflowEngine.stepPassed(handler, request, response, authentication)
        }
        verify(exactly = 1) { publisher.publishEvent(any<ApplicationEvent>()) }
        verify(exactly = 1) { publisher.publishEvent(ofType<ChangePasswordSuccessEvent>()) }
        confirmVerified(accountFlows)
    }

    @Test
    fun `no answer is not a refused password`() {
        val outage = IdentityServerUnavailableException("no answer")
        every { accountFlows.completeMandatoryPasswordChange(EMAIL, "A_NEW_PASSWORD") } throws outage

        assertThatThrownBy { uut.resetPassword("A_NEW_PASSWORD", authentication, request, response) }.isSameAs(outage)

        confirmVerified(publisher, loginWorkflowEngine, failureHandler)
    }

    @Test
    fun `a refused password goes back to the page, with no success`() {
        every { accountFlows.completeMandatoryPasswordChange(EMAIL, "A_NEW_PASSWORD") } throws
                PasswordPolicyViolation("refused")

        uut.resetPassword("A_NEW_PASSWORD", authentication, request, response)

        verify(exactly = 0) { publisher.publishEvent(ofType<ChangePasswordSuccessEvent>()) }
        verify(exactly = 1) { publisher.publishEvent(ofType<ChangePasswordFailureEvent>()) }
        verify { failureHandler.onAuthenticationFailure(request, response, any()) }
        verify(exactly = 0) { loginWorkflowEngine.stepPassed(any(), any(), any(), any()) }
    }
}
