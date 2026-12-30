package com.vauthenticator.identity.account.api

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import tools.jackson.databind.ObjectMapper
import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.role.adapter.security.SecurityContextAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.UpdateAccountAsAdmin
import com.vauthenticator.identity.account.domain.AdminAccountApiRequest
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AccountFixture
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.support.holding
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Clock
import java.time.Instant

@ExtendWith(MockKExtension::class)
internal class AdminApiAccountEndPointTest {

    lateinit var mokMvc: MockMvc

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>

    private val objectMapper = ObjectMapper()

    @BeforeEach
    internal fun setUp() {
        mokMvc = MockMvcBuilders.standaloneSetup(
            AdminApiAccountEndPoint(
                accountRepository,
                UpdateAccountAsAdmin(
                    accountRepository,
                    AccountAdministration(SecurityContextAdministration()),
                    eventsDispatcher,
                    Clock.systemUTC()
                ),
                ApiPermissions()
            )
        ).setControllerAdvice(ApiExceptionAdvice()).build()
    }

    @AfterEach
    internal fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    @Test
    internal fun `find an account by email`() {
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-reader"))

        every { accountRepository.accountFor("anemail@domain.com") } returns AccountFixture.anAccount()

        mokMvc.perform(
            get("/api/admin/accounts/anemail@domain.com/email")
                .principal(jwtAuthenticationToken)
        )
            .andExpect(status().isOk)

        verify { accountRepository.accountFor("anemail@domain.com") }
    }

    @Test
    internal fun `find an account under a failed-login lock shows when the lock ends`() {
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-reader"))
        val locked = AccountFixture.anAccount()
            .lockUntil(Instant.parse("2026-10-25T10:16:30Z"))

        every { accountRepository.accountFor("anemail@domain.com") } returns locked

        mokMvc.perform(
            get("/api/admin/accounts/anemail@domain.com/email")
                .principal(jwtAuthenticationToken)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accountLocked").value(true))
            .andExpect(jsonPath("$.lockedUntil").value("2026-10-25T10:16:30Z"))
    }

    @Test
    internal fun `find an account by email fails for insufficient scope`() {
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("mfa:enrollment"))

        mokMvc.perform(
            get("/api/admin/accounts/anemail@domain.com/email")
                .principal(jwtAuthenticationToken)
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { accountRepository.accountFor(any()) }
    }

    @Test
    internal fun `set an account as disabled`() {
        val representation = AdminAccountApiRequest(email = "anemail@domain.com", enabled = false)
        val masterAccount = AccountFixture.anAccount().copy(enabled = false)
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-writer"))

        val written = accountRepository.holding("anemail@domain.com", AccountFixture.anAccount())

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(jwtAuthenticationToken)
        )
            .andExpect(status().isNoContent)

        assertEquals(listOf(masterAccount), written)
    }

    @Test
    internal fun `set an account as disabled fails for insufficient scope`() {
        val representation = AdminAccountApiRequest(email = "anemail@domain.com", enabled = false)
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("mfa:enrollment"))

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(jwtAuthenticationToken)
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }

    @Test
    internal fun `when the account is not found`() {
        val representation = AdminAccountApiRequest(email = "anemail@domain.com", enabled = false)
        val jwtAuthenticationToken = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-writer"))

        accountRepository.holding("anemail@domain.com", null)

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(jwtAuthenticationToken)
        )
            .andExpect(status().isNoContent)
    }

    @Test
    internal fun `find an account by email is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))

        mokMvc.perform(
            get("/api/admin/accounts/anemail@domain.com/email")
                .principal(sessionUser)
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { accountRepository.accountFor(any()) }
    }

    @Test
    internal fun `set an account as disabled is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        val representation = AdminAccountApiRequest(email = "anemail@domain.com", enabled = false)

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(sessionUser)
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }

    @Test
    internal fun `giving an account the administrator role is forbidden for a caller that is not an administrator`() {
        val representation = AdminAccountApiRequest(
            email = "anemail@domain.com",
            accountLocked = false,
            authorities = setOf(VAUTHENTICATOR_ADMIN)
        )
        val accountWriter = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-writer"))
        // the security filter chain fills the context in production; standalone MockMvc does not
        SecurityContextHolder.getContext().authentication = accountWriter

        val written = accountRepository.holding("anemail@domain.com", AccountFixture.anAccount())

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(accountWriter)
        ).andExpect(status().isForbidden)

        assertEquals(emptyList<Account>(), written)
    }

    @Test
    internal fun `disabling an administrator account is forbidden for a caller that is not an administrator`() {
        val representation = AdminAccountApiRequest(
            email = "anemail@domain.com",
            enabled = false,
            accountLocked = false,
            authorities = setOf(VAUTHENTICATOR_ADMIN)
        )
        val accountWriter = m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-writer"))
        // the security filter chain fills the context in production; standalone MockMvc does not
        SecurityContextHolder.getContext().authentication = accountWriter

        val written = accountRepository.holding(
            "anemail@domain.com",
            AccountFixture.anAccount().copy(authorities = setOf(VAUTHENTICATOR_ADMIN))
        )

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(accountWriter)
        ).andExpect(status().isForbidden)

        assertEquals(emptyList<Account>(), written)
    }

    @Test
    internal fun `find an account that does not exist answers with an empty body`() {
        every { accountRepository.accountFor("anemail@domain.com") } returns null

        mokMvc.perform(
            get("/api/admin/accounts/anemail@domain.com/email")
                .principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:account-reader")))
        )
            .andExpect(status().isOk)
            .andExpect(content().string(""))
    }

    @Test
    internal fun `saving an account is unauthorized for a token without a client app, before anything is read`() {
        val representation = AdminAccountApiRequest(email = "anemail@domain.com", enabled = false)

        mokMvc.perform(
            put("/api/admin/accounts")
                .contentType(APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(representation))
                .principal(principalWithClaims(mapOf("scope" to listOf("admin:account-writer"))))
        )
            .andExpect(status().isUnauthorized)
            .andExpect(header().string("WWW-Authenticate", "Bearer"))

        verify(exactly = 0) { accountRepository.accountFor(any()) }
        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }
}
