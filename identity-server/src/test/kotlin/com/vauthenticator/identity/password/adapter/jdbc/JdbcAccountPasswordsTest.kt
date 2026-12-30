package com.vauthenticator.identity.password.adapter.jdbc

import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.password.domain.UnknownAccountPasswordException
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val A_NEW_HASH = "{bcrypt}a-new-password-hash"
private const val ANOTHER_EMAIL = "another@email.com"

class JdbcAccountPasswordsTest {

    private val accounts = JdbcAccountRepository(jdbcClient, transactions)
    private val uut = JdbcAccountPasswords(jdbcClient)

    private val account = anAccount().copy(mandatoryAction = AccountMandatoryAction.RESET_PASSWORD)
    private val anotherAccount = account.copy(username = ANOTHER_EMAIL, email = ANOTHER_EMAIL)

    @BeforeEach
    fun setUp() {
        resetDb()
        accounts.create(account, A_PASSWORD_HASH)
        accounts.create(anotherAccount, A_PASSWORD_HASH)
    }

    @Test
    fun `the hash of an account is read`() {
        assertEquals(A_PASSWORD_HASH, uut.hashOf(EMAIL))
    }

    @Test
    fun `change replaces the hash and nothing else`() {
        uut.change(EMAIL, A_NEW_HASH)

        assertEquals(A_NEW_HASH, uut.hashOf(EMAIL))
        assertEquals(account, accounts.accountFor(EMAIL))
        assertEquals(A_PASSWORD_HASH, uut.hashOf(ANOTHER_EMAIL))
    }

    @Test
    fun `completing a mandatory change clears the mandatory action`() {
        uut.completeMandatoryChange(EMAIL, A_NEW_HASH)

        assertEquals(A_NEW_HASH, uut.hashOf(EMAIL))
        assertEquals(account.copy(mandatoryAction = AccountMandatoryAction.NO_ACTION), accounts.accountFor(EMAIL))
        assertEquals(anotherAccount, accounts.accountFor(ANOTHER_EMAIL))
        assertEquals(A_PASSWORD_HASH, uut.hashOf(ANOTHER_EMAIL))
    }

    @Test
    fun `an unknown username has no hash`() {
        assertNull(uut.hashOf("unknown@email.com"))
    }

    @Test
    fun `changing the password of an unknown username fails, without saying who or what`() {
        listOf(uut::change, uut::completeMandatoryChange).forEach { write ->
            val refused = assertThrows(UnknownAccountPasswordException::class.java) {
                write("unknown@email.com", A_NEW_HASH)
            }

            assertFalse(refused.message.orEmpty().contains("unknown@email.com"))
            assertFalse(refused.message.orEmpty().contains(A_NEW_HASH))
        }
    }
}
