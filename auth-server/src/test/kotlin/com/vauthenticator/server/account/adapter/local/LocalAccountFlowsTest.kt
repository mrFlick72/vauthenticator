package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.server.account.api.AccountRepresentation
import com.vauthenticator.server.account.api.SignUpAccountConverter
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.account.domain.emailverification.VerifyEMailChallenge
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.mfa.domain.MfaAssociationFailureException
import com.vauthenticator.server.mfa.domain.MfaAssociationFailureReason
import com.vauthenticator.server.password.api.ResetPasswordRequest
import com.vauthenticator.server.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.server.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.server.password.domain.resetpassword.ResetAccountPassword
import com.vauthenticator.server.support.ClientAppFixture.aClientAppId
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import com.vauthenticator.server.ticket.domain.TicketId
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class LocalAccountFlowsTest {

    @MockK
    lateinit var signUpUse: SignUpUse

    @MockK
    lateinit var issueResetPasswordChallenge: IssueResetPasswordChallenge

    @MockK
    lateinit var resetAccountPassword: ResetAccountPassword

    @MockK
    lateinit var verifyEMailChallenge: VerifyEMailChallenge

    @MockK
    lateinit var completeMandatoryPasswordChange: CompleteMandatoryPasswordChange

    private lateinit var uut: LocalAccountFlows

    private val newAccount = NewAccount(
        email = EMAIL,
        password = "A_Passw0rd!",
        firstName = "A First Name",
        lastName = "A Last Name",
        birthDate = "1990-12-11",
        phone = "+39 333 1234567",
        locale = "it-IT"
    )

    @BeforeEach
    fun setUp() {
        uut = LocalAccountFlows(
            signUpUse,
            issueResetPasswordChallenge,
            resetAccountPassword,
            verifyEMailChallenge,
            completeMandatoryPasswordChange
        )
    }

    @Test
    fun `a sign-up registers the account the signup API registers`() {
        every { signUpUse.execute(any(), any()) } just runs

        uut.signUp(newAccount, aClientAppId())

        val representation = AccountRepresentation(
            email = EMAIL,
            password = "A_Passw0rd!",
            firstName = "A First Name",
            lastName = "A Last Name",
            birthDate = "1990-12-11",
            phone = "+39 333 1234567",
            locale = "it-IT"
        )
        verify {
            signUpUse.execute(aClientAppId(), SignUpAccountConverter.fromRepresentationToSignedUpAccount(representation))
        }
    }

    @Test
    fun `a sign-up may leave out birth date, phone and locale`() {
        every { signUpUse.execute(any(), any()) } just runs

        uut.signUp(newAccount.copy(birthDate = null, phone = null, locale = null), aClientAppId())

        verify {
            signUpUse.execute(aClientAppId(), match { it.birthDate == null && it.phone == null && it.locale == null })
        }
    }

    @Test
    fun `a new account does not tell its password`() {
        assertFalse(newAccount.toString().contains("A_Passw0rd!"))
    }

    @Test
    fun `a reset password challenge is issued for the email`() {
        every { issueResetPasswordChallenge.issueFor(EMAIL) } just runs

        uut.issueResetPasswordChallenge(EMAIL)

        verify { issueResetPasswordChallenge.issueFor(EMAIL) }
    }

    @Test
    fun `a password is reset with its ticket`() {
        val request = ResetPasswordRequest("A_New_Passw0rd!")
        every { resetAccountPassword.resetPasswordFromMailChallenge(TicketId("A_TICKET"), request) } just runs

        uut.resetPassword("A_TICKET", "A_New_Passw0rd!")

        verify { resetAccountPassword.resetPasswordFromMailChallenge(TicketId("A_TICKET"), request) }
    }

    @Test
    fun `an email is verified with its ticket`() {
        every { verifyEMailChallenge.verifyMail("A_TICKET") } just runs

        uut.verifyEmail("A_TICKET")

        verify { verifyEMailChallenge.verifyMail("A_TICKET") }
    }

    @Test
    fun `a ticket that does not verify an email is not valid`() {
        every { verifyEMailChallenge.verifyMail("A_TICKET") } throws
                MfaAssociationFailureException(MfaAssociationFailureReason.INVALID_TICKET, "not valid")

        assertThrows(InvalidTicketException::class.java) { uut.verifyEmail("A_TICKET") }
    }

    @Test
    fun `a mandatory password change is completed`() {
        every { completeMandatoryPasswordChange.execute(EMAIL, "A_New_Passw0rd!") } just runs

        uut.completeMandatoryPasswordChange(EMAIL, "A_New_Passw0rd!")

        verify { completeMandatoryPasswordChange.execute(EMAIL, "A_New_Passw0rd!") }
    }
}
