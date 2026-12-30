package com.vauthenticator.identity.password.domain.changepassword

import com.vauthenticator.identity.account.adapter.jdbc.JdbcAccountRepository
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.password.adapter.jdbc.JdbcAccountPasswords
import com.vauthenticator.identity.password.adapter.jdbc.JdbcPasswordHistoryRepository
import com.vauthenticator.identity.password.domain.MinimumCharacterPasswordPolicy
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.aPasswordHasher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock

class CompleteMandatoryPasswordChangeTest {

    private val accountRepository = JdbcAccountRepository(jdbcClient, transactions)
    private val accountPasswords = JdbcAccountPasswords(jdbcClient)
    private val history = JdbcPasswordHistoryRepository(1, 3, Clock.systemUTC(), jdbcClient)
    private val events = RecordingEventsDispatcher()

    private val uut = CompleteMandatoryPasswordChange(
        MinimumCharacterPasswordPolicy(8),
        aPasswordHasher,
        accountRepository,
        accountAdministrationFor(notAnAdministrator),
        accountPasswords,
        history,
        events,
        Clock.systemUTC()
    )

    @BeforeEach
    fun setUp() {
        resetDb()
        accountRepository.create(
            anAccount().copy(mandatoryAction = AccountMandatoryAction.RESET_PASSWORD), A_PASSWORD_HASH
        )
    }

    private fun historyRows() =
        jdbcClient.sql("SELECT password FROM PASSWORD_HISTORY").query(String::class.java).list()

    private fun mandatoryAction() = accountRepository.accountFor(EMAIL)?.mandatoryAction

    @Test
    fun `the password changes and the mandatory action is cleared`() {
        uut.execute(EMAIL, "a new password")

        assertEquals("hash-of-a new password", accountPasswords.hashOf(EMAIL))
        assertEquals(AccountMandatoryAction.NO_ACTION, mandatoryAction())
        // the rows: load answers at most the passwords the policy looks at
        assertEquals(listOf("hash-of-a new password"), historyRows())
        assertEquals(PasswordWasChanged, (events.dispatched.single() as ChangePasswordEvent).payload)
    }

    @Test
    fun `a refused password leaves the mandatory action`() {
        assertThrows(PasswordPolicyViolation::class.java) { uut.execute(EMAIL, "weak") }

        assertEquals(A_PASSWORD_HASH, accountPasswords.hashOf(EMAIL))
        assertEquals(AccountMandatoryAction.RESET_PASSWORD, mandatoryAction())
        assertTrue(events.dispatched.isEmpty())
    }
}
