package com.vauthenticator.server.account.adapter.jdbc

import com.vauthenticator.server.account.domain.AccountPattern
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.adapter.AbstractAccountRepositoryTest
import com.vauthenticator.server.role.adapter.jdbc.JdbcRoleRepository
import com.vauthenticator.server.role.domain.RoleRepository
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.JdbcUtils.jdbcClient
import com.vauthenticator.server.support.JdbcUtils.resetDb
import com.vauthenticator.server.support.protectedRoleNames
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

class JdbcAccountRepositoryTest : AbstractAccountRepositoryTest() {

    override fun initUnitUnderTest(roleRepository: RoleRepository): AccountRepository =
        JdbcAccountRepository(jdbcClient)

    override fun initRoleRepository(): RoleRepository = JdbcRoleRepository(jdbcClient, protectedRoleNames)

    override fun resetDatabase() {
        resetDb()
    }

    @Test
    fun `when an account is saved the groups of the other accounts are preserved`() {
        jdbcClient.sql("INSERT INTO GROUPS (name, description) VALUES (:name, :description)")
            .param("name", "a_group")
            .param("description", "description")
            .update()
        val uut = JdbcAccountRepository(jdbcClient)
        val account = anAccount().copy(groups = setOf("a_group"))
        val anotherAccount = account.copy(username = "another@email.com", email = "another@email.com")
        uut.save(account)
        uut.save(anotherAccount)

        uut.save(account.copy(firstName = "A_NEW_FIRSTNAME"))

        assertEquals(anotherAccount, uut.accountFor(anotherAccount.username))
    }

    @Test
    fun `when an account is saved its credentials expiry is stored apart from its account expiry`() {
        val uut = JdbcAccountRepository(jdbcClient)
        val account = anAccount().copy(accountNonExpired = true, credentialsNonExpired = false)

        uut.save(account)
        assertEquals(account, uut.accountFor(account.username))

        val updated = account.copy(accountNonExpired = false, credentialsNonExpired = true)
        uut.save(updated)
        assertEquals(updated, uut.accountFor(account.username))
    }

    @Test
    fun `when an account is created its credentials expiry is stored apart from its account expiry`() {
        val uut = JdbcAccountRepository(jdbcClient)
        val account = anAccount().copy(accountNonExpired = true, credentialsNonExpired = false)

        uut.create(account)

        assertEquals(account, uut.accountFor(account.username))
    }

    @Test
    fun `when an account under a failed-login lock is saved the lock end is stored and can be cleared`() {
        val uut = JdbcAccountRepository(jdbcClient)
        val locked = anAccount().lockUntil(Instant.parse("2026-10-25T10:16:30Z"))

        uut.save(locked)
        assertEquals(locked, uut.accountFor(locked.username))

        val unlocked = locked.unlock()
        uut.save(unlocked)
        assertEquals(unlocked, uut.accountFor(locked.username))
    }

    @Test
    fun `when an account under a failed-login lock is created the lock end is stored`() {
        val uut = JdbcAccountRepository(jdbcClient)
        val locked = anAccount().lockUntil(Instant.parse("2026-10-25T10:16:30Z"))

        uut.create(locked)

        assertEquals(locked, uut.accountFor(locked.username))
    }

    @Test
    fun `usernames matching an account pattern are found`() {
        val userNames = listOf(
            "alice@gmail.com", "Bob@Gmail.COM", "carol@example.com", "a_b@example.com", "axb@example.com", "a%b@example.com"
        )
        val uut = JdbcAccountRepository(jdbcClient)
        userNames.forEach { uut.create(anAccount().copy(username = it, email = it)) }
        fun allMatching(pattern: String) = uut.findUserNamesMatching(AccountPattern(pattern), after = null, size = 100)

        assertEquals(userNames.sorted(), allMatching("*"))
        assertEquals(listOf("Bob@Gmail.COM", "alice@gmail.com"), allMatching("*@gmail.com"))
        assertEquals(listOf("carol@example.com"), allMatching("carol@example.com"))
        assertEquals(listOf("a_b@example.com"), allMatching("a_b@*"))
        assertEquals(listOf("a%b@example.com"), allMatching("a%b@*"))
        assertEquals(emptyList<String>(), allMatching("*@gmial.com"))
    }

    @Test
    fun `usernames matching an account pattern are read with keyset pagination`() {
        val userNames = listOf("a@x.com", "b@x.com", "c@x.com", "d@x.com", "e@x.com")
        val uut = JdbcAccountRepository(jdbcClient)
        userNames.forEach { uut.create(anAccount().copy(username = it, email = it)) }

        val firstPage = uut.findUserNamesMatching(AccountPattern("*"), after = null, size = 3)
        val secondPage = uut.findUserNamesMatching(AccountPattern("*"), after = firstPage.last(), size = 3)
        val thirdPage = uut.findUserNamesMatching(AccountPattern("*"), after = secondPage.last(), size = 3)

        assertEquals(userNames, firstPage + secondPage)
        assertEquals(emptyList<String>(), thirdPage)
    }

}
