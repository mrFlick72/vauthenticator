package com.vauthenticator.server.account.api

import com.fasterxml.jackson.databind.ObjectMapper
import com.vauthenticator.server.account.adapter.local.LocalAccountFlows
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountRegistrationException
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.account.web.MailVerificationController
import com.vauthenticator.server.password.api.ResetPasswordEndPoint
import com.vauthenticator.server.password.domain.PasswordPolicyViolation
import com.vauthenticator.server.role.domain.Role
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import jakarta.servlet.ServletException
import com.vauthenticator.server.role.adapter.security.SecurityContextAdministration
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.SaveAccount
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.role.domain.PermissionValidator
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.ClientAppFixture
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.SecurityFixture.principalFor
import com.vauthenticator.server.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.server.web.ExceptionAdviceController
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup

private const val ENDPOINT = "/api/accounts"

@ExtendWith(MockKExtension::class)
internal class AccountEndPointTest {

    lateinit var mokMvc: MockMvc

    @MockK
    lateinit var clientApplicationRepository: ClientApplicationRepository

    @MockK
    lateinit var accountFlows: AccountFlows

    @MockK
    lateinit var accountRepository: AccountRepository

    private val objectMapper = ObjectMapper()

    private val representation = AccountRepresentation(
        email = EMAIL,
        password = "secret",
        firstName = "A First Name",
        lastName = "A Last Name",
        authorities = emptyList(),
        birthDate = "",
        phone = Phone.nullValue().formattedPhone()
    )

    private val newAccount = NewAccount(
        email = EMAIL,
        password = "secret",
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = "",
        phone = Phone.nullValue().formattedPhone(),
        locale = ""
    )

    private val masterAccount = anAccount().copy(
        accountNonExpired = true,
        emailVerified = false,
        accountNonLocked = false,
        credentialsNonExpired = true,
        enabled = false,
    )

    @BeforeEach
    internal fun setUp() {
        mokMvc = mockMvcFor(accountFlows)
    }

    @Test
    internal fun `sign up a new account`() {
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        every { accountFlows.signUp(newAccount, clientAppId) } just runs
        every { clientApplicationRepository.findOne(clientAppId) } returns
            ClientAppFixture.aClientApp(
                ClientAppId(A_CLIENT_APP_ID)
            )

        mokMvc.perform(
            post(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(
                    principalFor(
                        A_CLIENT_APP_ID,
                        EMAIL,
                        listOf(VAUTHENTICATOR_ADMIN),
                        listOf(Scope.SIGN_UP.content)
                    )
                )
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(MockMvcResultMatchers.status().isCreated)

        verify { accountFlows.signUp(newAccount, clientAppId) }
    }

    @Test
    internal fun `sign up a new account like form ui with client app id in the session`() {
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        every { accountFlows.signUp(newAccount, clientAppId) } just runs
        every { clientApplicationRepository.findOne(clientAppId) } returns
            ClientAppFixture.aClientApp(
                ClientAppId(A_CLIENT_APP_ID),
            ).copy(scopes = Scopes.from(Scope.SIGN_UP))


        mokMvc.perform(
            post(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("clientId", A_CLIENT_APP_ID)
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(MockMvcResultMatchers.status().isCreated)

        verify { accountFlows.signUp(newAccount, clientAppId) }
    }

    @Test
    internal fun `update account details`() {
        val masterAccount = masterAccount.copy(
            accountNonExpired = true,
            emailVerified = true,
            accountNonLocked = true,
            credentialsNonExpired = true,
            enabled = true,
        )
        val clientAppId = A_CLIENT_APP_ID

        every { accountRepository.accountFor(EMAIL) } returns masterAccount
        every { accountRepository.save(masterAccount) } just runs

        mokMvc.perform(
            MockMvcRequestBuilders.put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(clientAppId, EMAIL, listOf(VAUTHENTICATOR_ADMIN)))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(MockMvcResultMatchers.status().isNoContent)

        verify { accountRepository.save(masterAccount) }
    }

    @Test
    internal fun `sign up a new account like form ui for an already logged in session user`() {
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        every { accountFlows.signUp(newAccount, clientAppId) } just runs
        every { clientApplicationRepository.findOne(clientAppId) } returns
            ClientAppFixture.aClientApp(
                ClientAppId(A_CLIENT_APP_ID),
            ).copy(scopes = Scopes.from(Scope.SIGN_UP))

        mokMvc.perform(
            post(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("clientId", A_CLIENT_APP_ID)
                .principal(principalFor(EMAIL))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(MockMvcResultMatchers.status().isCreated)

        verify { accountFlows.signUp(newAccount, clientAppId) }
    }

    @Test
    internal fun `update account details is unauthorized for a session user`() {
        mokMvc.perform(
            MockMvcRequestBuilders.put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN)))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(MockMvcResultMatchers.status().isUnauthorized)

        verify(exactly = 0) { accountRepository.save(any()) }
    }

    @Test
    internal fun `update account details for an email that is not the principal one is forbidden`() {
        every { accountRepository.accountFor(EMAIL) } returns masterAccount

        mokMvc.perform(
            MockMvcRequestBuilders.put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL))
                .content(objectMapper.writeValueAsString(representation.copy(email = "another@email.com")))
        )
            .andExpect(MockMvcResultMatchers.status().isForbidden)

        verify(exactly = 0) { accountRepository.save(any()) }
    }

    @Test
    internal fun `update account details without an email in the body updates the principal account`() {
        val storedAccount = masterAccount.copy(groups = setOf("A_STORED_GROUP"))
        val expected = storedAccount.copy(firstName = "A_NEW_FIRST_NAME")

        every { accountRepository.accountFor(EMAIL) } returns storedAccount
        every { accountRepository.save(expected) } just runs

        mokMvc.perform(
            MockMvcRequestBuilders.put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL))
                .content(
                    objectMapper.writeValueAsString(
                        representation.copy(
                            email = "",
                            firstName = "A_NEW_FIRST_NAME",
                            lastName = storedAccount.lastName,
                            groups = listOf("A_REQUEST_GROUP")
                        )
                    )
                )
        )
            .andExpect(MockMvcResultMatchers.status().isNoContent)

        verify { accountRepository.save(expected) }
    }

    @Test
    internal fun `roles and groups in a signup are ignored`() {
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        every { clientApplicationRepository.findOne(clientAppId) } returns
            ClientAppFixture.aClientApp(clientAppId).copy(scopes = Scopes.from(Scope.SIGN_UP))
        val created = slot<Account>()
        every { accountRepository.create(capture(created)) } just runs
        val signUpThroughTheRealRepository = mockMvcFor(
            LocalAccountFlows(
                SignUpUse(
                    mockk(relaxed = true),
                    accountRepository,
                    AccountAdministration(SecurityContextAdministration()),
                    mockk(relaxed = true),
                    mockk(relaxed = true)
                ),
                mockk(), mockk(), mockk(), mockk()
            )
        )

        signUpThroughTheRealRepository.perform(
            post(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("clientId", A_CLIENT_APP_ID)
                .content(
                    objectMapper.writeValueAsString(
                        representation.copy(
                            authorities = listOf(VAUTHENTICATOR_ADMIN, "A_ROLE"),
                            groups = listOf("A_GROUP")
                        )
                    )
                )
        )
            .andExpect(MockMvcResultMatchers.status().isCreated)

        assertEquals(setOf(Role.defaultRole().name), created.captured.authorities)
        assertEquals(emptySet<String>(), created.captured.groups)
    }

    // nothing here handles these refusals, so the server answers 500 as before (BrowserFlowsTest)
    @Test
    internal fun `a refused signup, reset or link answers as before`() {
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        every { clientApplicationRepository.findOne(clientAppId) } returns
            ClientAppFixture.aClientApp(clientAppId).copy(scopes = Scopes.from(Scope.SIGN_UP))
        val signUp = post(ENDPOINT)
            .contentType(MediaType.APPLICATION_JSON)
            .sessionAttr("clientId", A_CLIENT_APP_ID)
            .content(objectMapper.writeValueAsString(representation))
        val existing = AccountRegistrationException("exists", RuntimeException())
        listOf(PasswordPolicyViolation("refused"), existing).forEach { refusal ->
            every { accountFlows.signUp(any(), any()) } throws refusal
            assertUnhandled(refusal) { mokMvc.perform(signUp) }
        }

        listOf(InvalidTicketException("not valid"), PasswordPolicyViolation("refused")).forEach { refusal ->
            every { accountFlows.resetPassword("A_TICKET", "A_PASSWORD") } throws refusal
            val reset = standaloneSetup(ResetPasswordEndPoint(PermissionValidator(clientApplicationRepository), accountFlows))
                .setControllerAdvice(ExceptionAdviceController())
                .build()
            assertUnhandled(refusal) {
                reset.perform(
                    MockMvcRequestBuilders.put("/api/reset-password/A_TICKET")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""{"newPassword":"A_PASSWORD"}""")
                )
            }
        }

        val invalidLink = InvalidTicketException("not valid")
        every { accountFlows.verifyEmail("A_TICKET") } throws invalidLink
        val link = standaloneSetup(MailVerificationController(mockk(), accountFlows)).build()
        assertUnhandled(invalidLink) { link.perform(MockMvcRequestBuilders.get("/email-verify/A_TICKET")) }
    }

    private fun assertUnhandled(refusal: RuntimeException, request: () -> Unit) {
        assertEquals(refusal, assertThrows(ServletException::class.java) { request() }.cause)
    }

    private fun mockMvcFor(accountFlows: AccountFlows) = standaloneSetup(
        AccountEndPoint(
            PermissionValidator(clientApplicationRepository),
            accountFlows,
            SaveAccount(accountRepository, AccountAdministration(SecurityContextAdministration()))
        )
    )
        .setControllerAdvice(ExceptionAdviceController())
        .build()
}
