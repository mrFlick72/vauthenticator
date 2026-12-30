package com.vauthenticator.identity.account.adapter

import com.vauthenticator.identity.account.domain.AccountMandatoryAction.RESET_PASSWORD
import com.vauthenticator.identity.account.domain.AccountRegistrationException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.AccountUsernameChangeException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import com.vauthenticator.identity.support.A_PASSWORD_HASH
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.defaultRole
import com.vauthenticator.identity.support.protectedRoleNames
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

abstract class AbstractAccountRepositoryTest {

    private val role = Role("role", "description")
    private val anotherRole = Role("another_role", "description")
    private val account = anAccount(setOf(role, defaultRole))

    private lateinit var uut: AccountRepository
    private lateinit var roleRepository: RoleRepository

    abstract fun initUnitUnderTest(roleRepository: RoleRepository): AccountRepository
    abstract fun initRoleRepository(): RoleRepository
    abstract fun resetDatabase()

    @BeforeEach
    fun setUp() {
        resetDatabase()

        roleRepository = initRoleRepository()
        uut = initUnitUnderTest(roleRepository)


        roleRepository.save(Role(protectedRoleNames.first(), protectedRoleNames.first()))
        roleRepository.save(role)
        roleRepository.save(anotherRole)
    }

    @Test
    fun `find an account by email`() {
        uut.create(account, A_PASSWORD_HASH)
        val findByUsername = uut.accountFor(account.username)

        assertEquals(account, findByUsername)
    }

    @Test
    fun `find an account by email with reset password as mandatory action`() {
        val account = account.copy(mandatoryAction = RESET_PASSWORD)
        uut.create(account, A_PASSWORD_HASH)
        val actual = uut.accountFor(account.username)

        assertEquals(actual, account)
    }

    @Test
    fun `find an account by email after one master role delete`() {
        uut.create(account, A_PASSWORD_HASH)
        roleRepository.delete(role.name)

        val findByUsername = uut.accountFor(account.username)

        assertEquals(findByUsername, account.copy(authorities = setOf(protectedRoleNames.first())))
    }

    @Test
    fun `find an account by email when an account does not exist`() {
        uut.create(account, A_PASSWORD_HASH)
        val findByUsername = uut.accountFor("not-existing-user-name")

        assertEquals(findByUsername, null)
    }

    @Test
    fun `save an account by email`() {
        uut.create(account, A_PASSWORD_HASH)

        val findByUsername = uut.accountFor(account.username)
        assertEquals(findByUsername, account)

        val accountUpdated = account.copy(firstName = "A_NEW_FIRSTNAME", lastName = "A_NEW_LASTNAME")
        uut.update(account.username) { accountUpdated }

        val updatedFindByUsername = uut.accountFor(account.username)
        assertEquals(updatedFindByUsername, accountUpdated)
    }


    @Test
    fun `when overrides authorities to an accounts`() {
        val anotherAccount = account.copy(
            authorities = setOf("another_role")
        )
        uut.create(account, A_PASSWORD_HASH)
        uut.update(account.username) { anotherAccount }

        assertEquals(uut.accountFor(account.username), anotherAccount)
    }

    @Test
    fun `when an account is saved the authorities of the other accounts are preserved`() {
        val anotherAccount = account.copy(username = "another@email.com", email = "another@email.com")
        uut.create(account, A_PASSWORD_HASH)
        uut.create(anotherAccount, A_PASSWORD_HASH)

        uut.update(account.username) { it.copy(firstName = "A_NEW_FIRSTNAME") }

        assertEquals(anotherAccount, uut.accountFor(anotherAccount.username))
    }

    @Test
    fun `an update returns the account as it was before the change`() {
        uut.create(account, A_PASSWORD_HASH)

        val previous = uut.update(account.username) {
            it.firstName = "A_NEW_FIRSTNAME"
            it
        }

        assertEquals(account, previous)
        assertEquals("A_NEW_FIRSTNAME", uut.accountFor(account.username)?.firstName)
    }

    @Test
    fun `updating an account that does not exist changes and calls nothing`() {
        val previous = uut.update(account.username) { throw AssertionError("there is no account to change") }

        assertNull(previous)
        assertNull(uut.accountFor(account.username))
    }

    @Test
    fun `a refused change writes nothing`() {
        uut.create(account, A_PASSWORD_HASH)

        assertThrows(IllegalStateException::class.java) {
            uut.update(account.username) { throw IllegalStateException("refused") }
        }

        assertEquals(account, uut.accountFor(account.username))
    }

    @Test
    fun `an update cannot change the username`() {
        uut.create(account, A_PASSWORD_HASH)

        assertThrows(AccountUsernameChangeException::class.java) {
            uut.update(account.username) { it.copy(username = "another@email.com", firstName = "A_NEW_FIRSTNAME") }
        }

        assertEquals(account, uut.accountFor(account.username))
        assertNull(uut.accountFor("another@email.com"))
    }

    @Test
    internal fun `when a new account is created`() {
        uut.create(account, A_PASSWORD_HASH)

        assertEquals(uut.accountFor(account.username), account)
    }

    @Test
    internal fun `when a new account is created then once`() {
        uut.create(account, A_PASSWORD_HASH)

        val exception = assertThrows(AccountRegistrationException::class.java) {
            uut.create(account, A_PASSWORD_HASH)
        }

        // neither the message nor a cause may carry the email
        assertFalse(exception.message.orEmpty().contains(EMAIL))
        assertNull(exception.cause)
    }
}
