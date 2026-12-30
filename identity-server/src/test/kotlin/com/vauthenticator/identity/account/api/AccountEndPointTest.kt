package com.vauthenticator.identity.account.api

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.SaveAccount
import com.vauthenticator.identity.account.domain.UserLocale
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.role.adapter.security.SecurityContextAdministration
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.support.aPasswordHasher
import com.vauthenticator.identity.support.holding
import io.mockk.Called
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import jakarta.servlet.ServletException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.ObjectMapper
import java.time.Clock

private const val ENDPOINT = "/api/accounts"

@ExtendWith(MockKExtension::class)
internal class AccountEndPointTest {

    lateinit var mokMvc: MockMvc

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var signUp: SignUp

    private val objectMapper = ObjectMapper()

    private val signUpBody = """{"email":"$EMAIL","password":"a secret","firstName":"A First Name",""" +
        """"lastName":"A Last Name","birthDate":"2000-01-31","phone":"+39 333 1234567","locale":"it"}"""

    private val newAccount = NewAccount(
        email = EMAIL,
        password = "a secret",
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = Date.isoDateFor("2000-01-31"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = UserLocale.localeFrom("it")
    )

    private val representation = AccountRepresentation(
        email = EMAIL,
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = "",
        phone = Phone.nullValue().formattedPhone()
    )

    private val masterAccount = anAccount().copy(
        accountNonExpired = true,
        emailVerified = true,
        accountNonLocked = true,
        credentialsNonExpired = true,
        enabled = true,
    )

    @BeforeEach
    internal fun setUp() {
        mokMvc = MockMvcBuilders.standaloneSetup(
            AccountEndPoint(
                ApiPermissions(),
                SaveAccount(accountRepository, AccountAdministration(SecurityContextAdministration())),
                signUp
            )
        )
            .setControllerAdvice(ApiExceptionAdvice())
            .build()
    }

    @Test
    internal fun `update account details`() {
        val written = accountRepository.holding(EMAIL, masterAccount)

        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL, listOf(VAUTHENTICATOR_ADMIN)))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(status().isNoContent)

        assertEquals(listOf(masterAccount), written)
    }

    // callers of the authorization server's endpoint send it: it is ignored there and here
    @Test
    internal fun `a password in the body is ignored`() {
        val written = accountRepository.holding(EMAIL, masterAccount)

        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL))
                .content(
                    """{"email":"$EMAIL","password":"secret","firstName":"A First Name","lastName":"A Last Name"}"""
                )
        )
            .andExpect(status().isNoContent)

        assertEquals(listOf(masterAccount), written)
    }

    @Test
    internal fun `the account updated is the one named by user_name, not by sub`() {
        val written = accountRepository.holding(EMAIL, masterAccount)

        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalWithClaims(mapOf("sub" to "another-subject", "user_name" to EMAIL)))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(status().isNoContent)

        assertEquals(listOf(masterAccount), written)
    }

    @Test
    internal fun `update account details is unauthorized for a token without user_name`() {
        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalWithClaims(mapOf("sub" to EMAIL, "aud" to A_CLIENT_APP_ID)))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(status().isUnauthorized)
            .andExpect(header().string("WWW-Authenticate", "Bearer"))

        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }

    @Test
    internal fun `update account details is unauthorized for a session user`() {
        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN)))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(status().isUnauthorized)

        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }

    @Test
    internal fun `update account details for an email that is not the principal one is forbidden`() {
        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL))
                .content(objectMapper.writeValueAsString(representation.copy(email = "another@email.com")))
        )
            .andExpect(status().isForbidden)

        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }

    @Test
    internal fun `update account details without an email in the body updates the principal account`() {
        val storedAccount = masterAccount.copy(groups = setOf("A_STORED_GROUP"))
        val expected = storedAccount.copy(firstName = "A_NEW_FIRST_NAME")

        val written = accountRepository.holding(EMAIL, storedAccount)

        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL))
                .content(
                    objectMapper.writeValueAsString(
                        representation.copy(
                            email = "",
                            firstName = "A_NEW_FIRST_NAME",
                            lastName = storedAccount.lastName
                        )
                    )
                )
        )
            .andExpect(status().isNoContent)

        assertEquals(listOf(expected), written)
    }

    @Test
    internal fun `authorities and groups in the body are accepted and the stored ones are kept`() {
        val storedAccount = masterAccount.copy(authorities = setOf("A_STORED_ROLE"), groups = setOf("A_STORED_GROUP"))
        val written = accountRepository.holding(EMAIL, storedAccount)

        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(A_CLIENT_APP_ID, EMAIL))
                .content(
                    """{"firstName":"A First Name","lastName":"A Last Name",""" +
                        """"authorities":["A_REQUEST_ROLE"],"groups":["A_REQUEST_GROUP"]}"""
                )
        )
            .andExpect(status().isNoContent)

        assertEquals(listOf(storedAccount), written)
    }

    @Test
    internal fun `a caller that is not an account holder is forbidden`() {
        mokMvc.perform(
            put(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .principal(principalFor(EMAIL, EMAIL))
                .content(objectMapper.writeValueAsString(representation))
        )
            .andExpect(status().isForbidden)

        verify { accountRepository wasNot Called }
    }

    private fun signingUp(body: String = signUpBody) =
        post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body)

    @Test
    internal fun `a client app with the signup scope signs up an account`() {
        every { signUp.execute(A_CLIENT_APP_ID, newAccount) } just runs

        mokMvc.perform(signingUp().principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:signup"))))
            .andExpect(status().isCreated)

        verify { signUp.execute(A_CLIENT_APP_ID, newAccount) }
    }

    @Test
    internal fun `an administrator signs up an account`() {
        every { signUp.execute(A_CLIENT_APP_ID, newAccount) } just runs

        mokMvc.perform(signingUp().principal(principalFor(A_CLIENT_APP_ID, EMAIL, listOf(VAUTHENTICATOR_ADMIN))))
            .andExpect(status().isCreated)
    }

    @Test
    internal fun `roles and groups in a signup are ignored`() {
        val accounts = mockk<AccountRepository>()
        val created = slot<Account>()
        every { accounts.create(capture(created), any()) } just runs
        every { accounts.accountFor(EMAIL) } returns null
        val realSignUp = SignUp(
            mockk(relaxed = true),
            aPasswordHasher,
            mockk(relaxed = true),
            accounts,
            accounts,
            AccountAdministration(SecurityContextAdministration()),
            RecordingEventsDispatcher(),
            Clock.systemUTC()
        )
        val endPoint = MockMvcBuilders.standaloneSetup(
            AccountEndPoint(ApiPermissions(), mockk(), realSignUp)
        ).setControllerAdvice(ApiExceptionAdvice()).build()

        endPoint.perform(
            signingUp(
                """{"email":"$EMAIL","password":"a secret","authorities":["$VAUTHENTICATOR_ADMIN"],""" +
                    """"groups":["A_GROUP"]}"""
            ).principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:signup")))
        )
            .andExpect(status().isCreated)

        assertEquals(setOf("ROLE_USER"), created.captured.authorities)
        assertEquals(emptySet<String>(), created.captured.groups)
    }

    @Test
    internal fun `a signup without the scope is forbidden`() {
        mokMvc.perform(signingUp().principal(principalFor(A_CLIENT_APP_ID, EMAIL)))
            .andExpect(status().isForbidden)

        verify { signUp wasNot Called }
    }

    @Test
    internal fun `a signup is unauthorized for a session user and for nobody`() {
        mokMvc.perform(signingUp().principal(principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))))
            .andExpect(status().isUnauthorized)
        mokMvc.perform(signingUp())
            .andExpect(status().isUnauthorized)

        verify { signUp wasNot Called }
    }

    // unmapped, so the running server answers 500, as the authorization server does
    @Test
    internal fun `a refused signup is not mapped to a status`() {
        every { signUp.execute(any(), any()) } throws PasswordPolicyViolation("too short")

        val error = assertThrows(ServletException::class.java) {
            mokMvc.perform(signingUp().principal(m2mPrincipalFor(A_CLIENT_APP_ID, listOf("admin:signup"))))
        }

        assertTrue(error.cause is PasswordPolicyViolation)
    }

    @Test
    internal fun `a signup representation does not show its password`() {
        assertFalse(SignUpRepresentation(email = EMAIL, password = "a secret").toString().contains("a secret"))
    }
}
