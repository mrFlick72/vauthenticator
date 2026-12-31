package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.EMAIL
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class LocalAccountHoldersTest {

    @MockK
    lateinit var accountRepository: AccountRepository

    private lateinit var uut: LocalAccountHolders

    @BeforeEach
    fun setUp() {
        uut = LocalAccountHolders(accountRepository)
    }

    @Test
    fun `an account holder has the values of the account`() {
        every { accountRepository.accountFor(EMAIL) } returns anAccount().copy(
            emailVerified = true,
            birthDate = Date.isoDateFor("1990-12-11"),
            phone = Phone.phoneFor("+39 333 1234567"),
            locale = UserLocale.localeFrom("it-IT"),
            authorities = setOf("A_ROLE"),
            groups = setOf("A_GROUP"),
            accountNonLocked = false,
            mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
        )

        val expected = AccountHolder(
            username = EMAIL,
            email = EMAIL,
            emailVerified = true,
            firstName = "A First Name",
            lastName = "A Last Name",
            birthDate = "1990-12-11",
            phone = "+39 333 1234567",
            locale = "it-IT",
            authorities = setOf("A_ROLE"),
            groups = setOf("A_GROUP"),
            enabled = true,
            accountNonLocked = false,
            mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
        )
        assertEquals(expected, uut.find(EMAIL))
    }

    @Test
    fun `an account that does not exist is null`() {
        every { accountRepository.accountFor(EMAIL) } returns null

        assertNull(uut.find(EMAIL))
    }

    @Test
    fun `an account that cannot be read is not one that does not exist`() {
        val failure = IllegalStateException("no database")
        every { accountRepository.accountFor(EMAIL) } throws failure

        val unavailable = assertThrows(IdentityServerUnavailableException::class.java) { uut.find(EMAIL) }

        assertEquals(failure, unavailable.cause)
    }
}
