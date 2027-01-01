package com.vauthenticator.server.account.adapter

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.EMAIL
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

class RequestScopedAccountHoldersTest {

    private val account = anAccountHolder()
    private val outage = IdentityServerUnavailableException("no answer")

    private val identityServer = mockk<AccountHolders> { every { find(any()) } returns account }
    private val passwordChecker = mockk<PasswordChecker>()
    private val accountFlows = mockk<AccountFlows>(relaxed = true)

    private val uut = RequestScopedAccountHolders(identityServer)

    @BeforeEach
    fun setUp() = aRequest()

    @AfterEach
    fun tearDown() = RequestContextHolder.resetRequestAttributes()

    @Test
    fun `one request asks once`() {
        repeat(3) { assertThat(uut.find(EMAIL)).isEqualTo(account) }

        assertAsked(1)
    }

    @Test
    fun `one request asks once for an unknown account too, and for each username`() {
        every { identityServer.find("nobody") } returns null

        repeat(2) { assertThat(uut.find("nobody")).isNull() }
        assertThat(uut.find(EMAIL)).isEqualTo(account)

        verify(exactly = 1) { identityServer.find("nobody") }
        assertAsked(1)
    }

    @Test
    fun `the next request asks again`() {
        uut.find(EMAIL)
        aRequest()
        uut.find(EMAIL)

        assertAsked(2)
    }

    @Test
    fun `without a request nothing is remembered`() {
        RequestContextHolder.resetRequestAttributes()

        repeat(2) { uut.find(EMAIL) }

        assertAsked(2)
    }

    @Test
    fun `a change in the request is seen after it`() {
        val flows = ForgettingAccountFlows(accountFlows, uut)
        listOf<AccountFlows.() -> Unit>(
            { signUp(mockk<NewAccount>(), ClientAppId("a-client-app")) },
            { issueResetPasswordChallenge(EMAIL) },
            { resetPassword("a-ticket", "a-password") },
            { verifyEmail("a-ticket") },
            { completeMandatoryPasswordChange(EMAIL, "a-password") }
        ).forEach { change ->
            aRequest()
            every { identityServer.find(EMAIL) } returns account
            uut.find(EMAIL)
            every { identityServer.find(EMAIL) } returns account.copy(firstName = "Changed")

            flows.change()

            assertThat(uut.find(EMAIL)!!.firstName).isEqualTo("Changed")
        }
    }

    // it may have been done before the answer was lost
    @Test
    fun `a change with no answer is asked about too`() {
        every { accountFlows.verifyEmail(any()) } throws outage
        uut.find(EMAIL)

        assertThatThrownBy { ForgettingAccountFlows(accountFlows, uut).verifyEmail("a-ticket") }.isEqualTo(outage)

        uut.find(EMAIL)
        assertAsked(2)
    }

    @Test
    fun `the account of a proven password is the one the request goes on with`() {
        uut.find(EMAIL)
        val proven = account.copy(authorities = setOf("A_ROLE"))
        every { passwordChecker.check(EMAIL, "a-password", null) } returns PasswordCheck.Proven(proven)

        ForgettingPasswordChecker(passwordChecker, uut).check(EMAIL, "a-password", null)

        assertThat(uut.find(EMAIL)).isEqualTo(proven)
        assertAsked(1)
    }

    @Test
    fun `after a refused password, or no answer about it, the account is asked again`() {
        val checker = ForgettingPasswordChecker(passwordChecker, uut)
        every { passwordChecker.check(EMAIL, "wrong", null) } returns PasswordCheck.Refused(RefusalReason.LOCKED)
        every { passwordChecker.check(EMAIL, "lost", null) } throws outage

        uut.find(EMAIL)
        checker.check(EMAIL, "wrong", null)
        uut.find(EMAIL)
        assertThatThrownBy { checker.check(EMAIL, "lost", null) }.isEqualTo(outage)
        uut.find(EMAIL)

        assertAsked(3)
    }

    @Test
    fun `a failure is not remembered`() {
        every { identityServer.find(EMAIL) } throws outage
        assertThatThrownBy { uut.find(EMAIL) }.isEqualTo(outage)

        every { identityServer.find(EMAIL) } returns account

        assertThat(uut.find(EMAIL)).isEqualTo(account)
    }

    private fun aRequest() =
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest()))

    private fun assertAsked(times: Int) = verify(exactly = times) { identityServer.find(EMAIL) }
}
