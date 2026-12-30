package com.vauthenticator.identity.account.domain

import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.holding
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MockKExtension::class)
class SaveAccountTest {

    @MockK
    lateinit var accountRepository: AccountRepository

    lateinit var underTest: SaveAccount

    @BeforeEach
    fun setUp() {
        underTest = SaveAccount(accountRepository, accountAdministrationFor(notAnAdministrator))
    }

    @Test
    fun `when account data are updated`() {
        val account = anAccount().copy(firstName = "A_NEW_FIRST_NAME")

        val written = accountRepository.holding(account.email, account)

        underTest.execute(account.email, account)

        assertEquals(listOf(account), written)
    }

    @Test
    fun `when account is not found`() {
        val account = anAccount()

        val written = accountRepository.holding(account.email, null)

        underTest.execute(account.email, account)

        assertEquals(emptyList<Account>(), written)
    }

    @Test
    fun `when account data are updated identity and membership come from the stored account`() {
        val storedAccount = anAccount().copy(
            groups = setOf("A_STORED_GROUP"),
            authorities = setOf("A_STORED_ROLE"),
            mandatoryAction = AccountMandatoryAction.RESET_PASSWORD
        )
        val requestAccount = anAccount().copy(
            username = "",
            email = "",
            groups = setOf("A_REQUEST_GROUP"),
            authorities = setOf("A_REQUEST_ROLE"),
            mandatoryAction = AccountMandatoryAction.NO_ACTION,
            firstName = "A_NEW_FIRST_NAME",
            lastName = "A_NEW_LAST_NAME"
        )
        val expected = storedAccount.copy(firstName = "A_NEW_FIRST_NAME", lastName = "A_NEW_LAST_NAME")

        val written = accountRepository.holding(storedAccount.email, storedAccount)

        underTest.execute(storedAccount.email, requestAccount)

        assertEquals(listOf(expected), written)
    }

    @Test
    fun `when account data are updated for an email that is not the principal one`() {
        val storedAccount = anAccount()
        val requestAccount = anAccount().copy(username = "another@email.com", email = "another@email.com")

        assertThrows<AccountOwnershipException> { underTest.execute(storedAccount.email, requestAccount) }

        verify(exactly = 0) { accountRepository.update(any(), any()) }
    }
}
