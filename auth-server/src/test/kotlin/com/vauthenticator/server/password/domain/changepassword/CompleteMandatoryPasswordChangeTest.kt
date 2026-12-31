package com.vauthenticator.server.password.domain.changepassword

import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.AccountMandatoryAction.RESET_PASSWORD
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.password.domain.PasswordPolicyViolation
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.server.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.server.support.EMAIL
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val NEW_PASSWORD = "A_New_Passw0rd!"

@ExtendWith(MockKExtension::class)
class CompleteMandatoryPasswordChangeTest {

    @MockK
    lateinit var changePassword: ChangePassword

    @MockK
    lateinit var accountRepository: AccountRepository

    private lateinit var uut: CompleteMandatoryPasswordChange

    @BeforeEach
    fun setUp() {
        uut = CompleteMandatoryPasswordChange(
            changePassword, accountRepository, accountAdministrationFor(notAnAdministrator)
        )
    }

    @Test
    fun `the password is changed, then the mandatory action is cleared on the changed account`() {
        val changed = anAccount().copy(password = "the new hash", mandatoryAction = RESET_PASSWORD)
        every { changePassword.resetPasswordFor(any(), any()) } just runs
        every { accountRepository.accountFor(EMAIL) } returns changed
        every { accountRepository.save(any()) } just runs

        uut.execute(EMAIL, NEW_PASSWORD)

        verifyOrder {
            changePassword.resetPasswordFor(match { it.name == EMAIL }, ChangePasswordRequest(NEW_PASSWORD))
            accountRepository.accountFor(EMAIL)
            accountRepository.save(changed.copy(mandatoryAction = AccountMandatoryAction.NO_ACTION))
        }
    }

    @Test
    fun `a refused password leaves the mandatory action`() {
        every { changePassword.resetPasswordFor(any(), any()) } throws PasswordPolicyViolation("too short")

        assertThrows(PasswordPolicyViolation::class.java) { uut.execute(EMAIL, NEW_PASSWORD) }

        verify(exactly = 0) { accountRepository.save(any()) }
    }
}
