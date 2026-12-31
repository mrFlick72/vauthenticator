package com.vauthenticator.server.login

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.PasswordCheck
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.account.domain.RefusalReason
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.web.CurrentHttpServletRequestService
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.AccountExpiredException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.CredentialsExpiredException
import org.springframework.security.authentication.DisabledException
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.authentication.LockedException
import org.springframework.security.authentication.ProviderManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.AuthenticationException
import org.springframework.security.core.userdetails.User

private const val A_PASSWORD = "A_Passw0rd!"

@ExtendWith(MockKExtension::class)
class IdentityAuthenticationProviderTest {

    @MockK
    lateinit var passwordChecker: PasswordChecker

    @MockK
    lateinit var currentHttpServletRequestService: CurrentHttpServletRequestService

    private lateinit var uut: IdentityAuthenticationProvider

    private val clientAppId = ClientAppId(A_CLIENT_APP_ID)
    private val login = UsernamePasswordAuthenticationToken.unauthenticated(EMAIL, A_PASSWORD).apply { details = "details" }

    @BeforeEach
    fun setUp() {
        every { currentHttpServletRequestService.getServletRequest() } returns
                MockHttpServletRequest().apply { addParameter("client_id", A_CLIENT_APP_ID) }
        uut = IdentityAuthenticationProvider(passwordChecker, currentHttpServletRequestService)
    }

    @Test
    fun `a proven password gives a principal with the roles and no password`() {
        every { passwordChecker.check(EMAIL, A_PASSWORD, clientAppId) } returns
                PasswordCheck.Proven(anAccountHolder().copy(authorities = setOf("A_ROLE")))

        val actual = ProviderManager(uut).authenticate(login)

        val principal = actual.principal as User
        assertThat(principal.javaClass).isEqualTo(User::class.java)
        assertThat(principal.username).isEqualTo(EMAIL)
        assertThat(principal.password).isNull()
        assertThat(principal.authorities.map { it.authority }).containsExactly("A_ROLE")
        assertThat(actual.isAuthenticated).isTrue()
        assertThat(actual.credentials).isNull()
        assertThat(actual.details).isEqualTo("details")
        // the authorities claim of the tokens
        assertThat(actual.authorities.map { it.authority }).containsExactly("A_ROLE", "FACTOR_PASSWORD")
        verify(exactly = 1) { passwordChecker.check(any(), any(), any()) }
    }

    @ParameterizedTest
    @EnumSource(RefusalReason::class)
    fun `each refusal reason gives its Spring exception`(reason: RefusalReason) {
        every { passwordChecker.check(EMAIL, A_PASSWORD, clientAppId) } returns PasswordCheck.Refused(reason)

        val refused = assertThrows(AuthenticationException::class.java) { uut.authenticate(login) }

        assertThat(refused.javaClass).isEqualTo(
            when (reason) {
                RefusalReason.BAD_CREDENTIALS -> BadCredentialsException::class.java
                RefusalReason.LOCKED -> LockedException::class.java
                RefusalReason.DISABLED -> DisabledException::class.java
                RefusalReason.ACCOUNT_EXPIRED -> AccountExpiredException::class.java
                RefusalReason.CREDENTIALS_EXPIRED -> CredentialsExpiredException::class.java
            }
        )
    }

    @Test
    fun `an unavailable identity server is not bad credentials`() {
        val unavailable = IdentityServerUnavailableException("no answer")
        every { passwordChecker.check(EMAIL, A_PASSWORD, clientAppId) } throws unavailable

        val refused = assertThrows(InternalAuthenticationServiceException::class.java) { uut.authenticate(login) }

        assertThat(refused.cause).isEqualTo(unavailable)
    }

    @Test
    fun `a login with no client app says so`() {
        every { currentHttpServletRequestService.getServletRequest() } returns MockHttpServletRequest()
        every { passwordChecker.check(EMAIL, A_PASSWORD, null) } returns PasswordCheck.Proven(anAccountHolder())

        uut.authenticate(login)

        verify { passwordChecker.check(EMAIL, A_PASSWORD, null) }
    }

    @Test
    fun `no password typed is an empty one`() {
        every { passwordChecker.check(EMAIL, "", clientAppId) } returns PasswordCheck.Refused(RefusalReason.BAD_CREDENTIALS)

        assertThrows(BadCredentialsException::class.java) {
            uut.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(EMAIL, null))
        }
    }
}
