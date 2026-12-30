package com.vauthenticator.identity.password.adapter

import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHistoryException
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val A_USERNAME = "A_USERNAME"

abstract class AbstractPasswordHistoryRepositoryTest {

    lateinit var uut: PasswordHistoryRepository

    abstract fun initPasswordHistoryRepository(): PasswordHistoryRepository
    abstract fun resetDatabase()
    abstract fun loadActualSizeFor(userName: String): List<Map<String, Any>>

    @BeforeEach
    fun setUp() {
        uut = initPasswordHistoryRepository()
        resetDatabase()
    }

    @Test
    fun `when store a new password in an empty the history`() {
        uut.store(A_USERNAME, Password("A_PASSWORD"))
        val history = uut.load(A_USERNAME)

        Assertions.assertEquals(1, history.size)
    }

    @Test
    fun `when store a new password in an non empty the history`() {
        uut.store(A_USERNAME, Password("A_PASSWORD 3"))
        uut.store(A_USERNAME, Password("A_PASSWORD 1"))
        uut.store(A_USERNAME, Password("A_PASSWORD 2"))
        uut.store(A_USERNAME, Password("A_PASSWORD 10"))
        uut.store(A_USERNAME, Password("A_PASSWORD 12"))
        uut.store(A_USERNAME, Password("A_PASSWORD 22"))
        uut.store(A_USERNAME, Password("A_PASSWORD 32"))
        uut.store(A_USERNAME, Password("A_PASSWORD 42"))
        val history = uut.load(A_USERNAME)

        val expected = listOf(
            Password("A_PASSWORD 42"),
            Password("A_PASSWORD 32"),
        )
        Assertions.assertEquals(expected, history)
        Assertions.assertEquals(3, loadActualSizeFor(A_USERNAME).size)
    }

    @Test
    fun `when store a new password in an non empty the history with less item then requested as limit`() {
        uut.store(A_USERNAME, Password("A_PASSWORD 3"))
        val history = uut.load(A_USERNAME)

        val expected = listOf(
            Password("A_PASSWORD 3"),
        )
        Assertions.assertEquals(expected, history)
        Assertions.assertEquals(1, loadActualSizeFor(A_USERNAME).size)
    }

    // the database's own message for a duplicate key holds the whole key: the email and the hash
    @Test
    fun `a password stored twice is refused without saying whose it is or what it is`() {
        uut.store(A_USERNAME, Password("A_PASSWORD"))

        val refused = Assertions.assertThrows(PasswordHistoryException::class.java) {
            uut.store(A_USERNAME, Password("A_PASSWORD"))
        }

        Assertions.assertNull(refused.cause)
        Assertions.assertFalse(refused.message.orEmpty().contains(A_USERNAME))
        Assertions.assertFalse(refused.message.orEmpty().contains("A_PASSWORD"))
    }

}
