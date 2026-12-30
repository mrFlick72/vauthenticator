package com.vauthenticator.identity.account.adapter.jdbc

import com.vauthenticator.identity.account.adapter.AbstractAccountRepositoryTest
import com.vauthenticator.identity.account.domain.AccountPattern
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.role.adapter.jdbc.JdbcRoleRepository
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.JdbcUtils.transactions
import com.vauthenticator.identity.support.protectedRoleNames
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class JdbcAccountRepositoryTest : AbstractAccountRepositoryTest() {

    private val repository = JdbcAccountRepository(jdbcClient, transactions)

    override fun initUnitUnderTest(roleRepository: RoleRepository): AccountRepository = repository

    override fun initRoleRepository(): RoleRepository = JdbcRoleRepository(jdbcClient, protectedRoleNames)

    override fun resetDatabase() {
        resetDb()
    }

    private fun passwordHashOf(username: String) =
        jdbcClient.sql("SELECT password FROM ACCOUNT WHERE username=:username")
            .param("username", username)
            .query(String::class.java)
            .single()

    @Test
    fun `updating an account leaves its password hash as it is`() {
        val account = anAccount()
        repository.create(account, A_PASSWORD_HASH)

        repository.update(account.username) { it.copy(firstName = "A_NEW_FIRSTNAME") }

        assertEquals(A_PASSWORD_HASH, passwordHashOf(account.username))
    }

    @Test
    fun `when an account is saved the groups of the other accounts are preserved`() {
        jdbcClient.sql("INSERT INTO GROUPS (name, description) VALUES (:name, :description)")
            .param("name", "a_group")
            .param("description", "description")
            .update()
        val account = anAccount().copy(groups = setOf("a_group"))
        val anotherAccount = account.copy(username = "another@email.com", email = "another@email.com")
        repository.create(account, A_PASSWORD_HASH)
        repository.create(anotherAccount, A_PASSWORD_HASH)

        repository.update(account.username) { it.copy(firstName = "A_NEW_FIRSTNAME") }

        assertEquals(anotherAccount, repository.accountFor(anotherAccount.username))
    }

    @Test
    fun `when an account is saved its credentials expiry is stored apart from its account expiry`() {
        val account = anAccount().copy(accountNonExpired = true, credentialsNonExpired = false)

        repository.create(account, A_PASSWORD_HASH)
        repository.update(account.username) { account }
        assertEquals(account, repository.accountFor(account.username))

        val updated = account.copy(accountNonExpired = false, credentialsNonExpired = true)
        repository.update(updated.username) { updated }
        assertEquals(updated, repository.accountFor(account.username))
    }

    @Test
    fun `when an account is created its credentials expiry is stored apart from its account expiry`() {
        val account = anAccount().copy(accountNonExpired = true, credentialsNonExpired = false)

        repository.create(account, A_PASSWORD_HASH)

        assertEquals(account, repository.accountFor(account.username))
    }

    @Test
    fun `when an account under a failed-login lock is saved the lock end is stored and can be cleared`() {
        val locked = anAccount().lockUntil(Instant.parse("2026-10-25T10:16:30Z"))
        repository.create(anAccount(), A_PASSWORD_HASH)

        repository.update(locked.username) { locked }
        assertEquals(locked, repository.accountFor(locked.username))

        val unlocked = locked.unlock()
        repository.update(unlocked.username) { unlocked }
        assertEquals(unlocked, repository.accountFor(locked.username))
    }

    @Test
    fun `when an account under a failed-login lock is created the lock end is stored`() {
        val locked = anAccount().lockUntil(Instant.parse("2026-10-25T10:16:30Z"))

        repository.create(locked, A_PASSWORD_HASH)

        assertEquals(locked, repository.accountFor(locked.username))
    }

    @Test
    fun `a NULL phone and a NULL locale are read as absent`() {
        val account = anAccount()
        repository.create(account, A_PASSWORD_HASH)
        jdbcClient.sql("UPDATE ACCOUNT SET phone=NULL, locale=NULL").update()

        assertEquals(account, repository.accountFor(account.username))
    }

    @Test
    fun `usernames matching an account pattern are found`() {
        val userNames = listOf(
            "alice@gmail.com", "Bob@Gmail.COM", "carol@example.com", "a_b@example.com", "axb@example.com", "a%b@example.com"
        )
        userNames.forEach { repository.create(anAccount().copy(username = it, email = it), A_PASSWORD_HASH) }
        fun allMatching(pattern: String) =
            repository.findUserNamesMatching(AccountPattern(pattern), after = null, size = 100)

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
        userNames.forEach { repository.create(anAccount().copy(username = it, email = it), A_PASSWORD_HASH) }

        val firstPage = repository.findUserNamesMatching(AccountPattern("*"), after = null, size = 3)
        val secondPage = repository.findUserNamesMatching(AccountPattern("*"), after = firstPage.last(), size = 3)
        val thirdPage = repository.findUserNamesMatching(AccountPattern("*"), after = secondPage.last(), size = 3)

        assertEquals(userNames, firstPage + secondPage)
        assertEquals(emptyList<String>(), thirdPage)
    }

    // the first change gives the second time to start: the row lock makes it wait until the first is written
    @Test
    fun `two concurrent updates of an account lose neither change`() {
        val account = anAccount()
        repository.create(account, A_PASSWORD_HASH)
        val firstIsChanging = CountDownLatch(1)
        val secondIsChanging = CountDownLatch(1)
        val threads = Executors.newFixedThreadPool(2)

        try {
            val first = threads.submit {
                repository.update(account.username) {
                    firstIsChanging.countDown()
                    secondIsChanging.await(500, TimeUnit.MILLISECONDS)
                    it.copy(firstName = "A_NEW_FIRSTNAME")
                }
            }
            val second = threads.submit {
                firstIsChanging.await(5, TimeUnit.SECONDS)
                repository.update(account.username) {
                    secondIsChanging.countDown()
                    it.copy(lastName = "A_NEW_LASTNAME")
                }
            }
            first.get(10, TimeUnit.SECONDS)
            second.get(10, TimeUnit.SECONDS)
        } finally {
            threads.shutdownNow()
        }

        assertEquals(
            account.copy(firstName = "A_NEW_FIRSTNAME", lastName = "A_NEW_LASTNAME"),
            repository.accountFor(account.username)
        )
    }
}
