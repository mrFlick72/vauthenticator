package com.vauthenticator.server.account.api

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountRegistrationException
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.account.domain.PasswordPolicyViolation
import com.vauthenticator.server.account.web.MailVerificationController
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.password.api.ResetPasswordEndPoint
import com.vauthenticator.server.role.domain.PermissionValidator
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.ClientAppFixture
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.SecurityFixture.principalFor
import com.vauthenticator.server.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import com.vauthenticator.server.web.ExceptionAdviceController
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import jakarta.servlet.ServletException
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

    private val objectMapper = ObjectMapper()

    private val representation = SignUpRepresentation(
        email = EMAIL,
        password = "secret",
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = "",
        phone = ""
    )

    private val newAccount = NewAccount(
        email = EMAIL,
        password = "secret",
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = "",
        phone = "",
        locale = ""
    )

    @BeforeEach
    internal fun setUp() {
        mokMvc = mockMvcFor(accountFlows)
    }

    @Test
    internal fun `an access token without a client app in the session is forbidden`() {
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
            .andExpect(MockMvcResultMatchers.status().isForbidden)

        verify(exactly = 0) { accountFlows.signUp(any(), any()) }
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
    internal fun `roles and groups in a signup are ignored`() {
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        every { accountFlows.signUp(newAccount, clientAppId) } just runs
        every { clientApplicationRepository.findOne(clientAppId) } returns
            ClientAppFixture.aClientApp(clientAppId).copy(scopes = Scopes.from(Scope.SIGN_UP))
        val withRolesAndGroups = objectMapper.valueToTree<ObjectNode>(representation).apply {
            putArray("authorities").add(VAUTHENTICATOR_ADMIN).add("A_ROLE")
            putArray("groups").add("A_GROUP")
        }

        mokMvc.perform(
            post(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("clientId", A_CLIENT_APP_ID)
                .content(withRolesAndGroups.toString())
        )
            .andExpect(MockMvcResultMatchers.status().isCreated)

        verify { accountFlows.signUp(newAccount, clientAppId) }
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
        val existing = AccountRegistrationException("exists")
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
            accountFlows
        )
    )
        .setControllerAdvice(ExceptionAdviceController())
        .build()
}
