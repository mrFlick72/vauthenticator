package com.vauthenticator.identity.password.domain.lifecycle

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.support.passwordLifeCycleRule
import com.vauthenticator.platform.extensions.toSha256
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import java.net.ConnectException
import java.sql.SQLException

@ExtendWith(MockKExtension::class)
class EvaluatePasswordLifeCycleRulesTest {

    @MockK
    private lateinit var passwordLifeCycleRepository: PasswordLifeCycleRepository

    @MockK
    private lateinit var passwordLifeCycleExecutor: PasswordLifeCycleExecutor

    lateinit var uut: EvaluatePasswordLifeCycleRules

    private val user1Rule = passwordLifeCycleRule.copy(userName = "user_1")
    private val user2Rule = passwordLifeCycleRule.copy(userName = "user_2")
    private val user3Rule = passwordLifeCycleRule.copy(userName = "user_3")

    @BeforeEach
    fun setUp() {
        uut = EvaluatePasswordLifeCycleRules(passwordLifeCycleRepository, passwordLifeCycleExecutor)
    }

    private val log = ListAppender<ILoggingEvent>()

    @BeforeEach
    fun captureTheLog() {
        log.start()
        (LoggerFactory.getLogger(EvaluatePasswordLifeCycleRules::class.java) as Logger).addAppender(log)
    }

    @AfterEach
    fun releaseTheLog() {
        (LoggerFactory.getLogger(EvaluatePasswordLifeCycleRules::class.java) as Logger).detachAppender(log)
    }

    @Test
    fun `when rules are processed page by page after the last seen rule`() {
        every { passwordLifeCycleRepository.findAllRulesAfter(after = null, size = 100) } returns listOf(user1Rule, user2Rule)
        every { passwordLifeCycleRepository.findAllRulesAfter(after = user2Rule, size = 100) } returns listOf(user3Rule)
        every { passwordLifeCycleRepository.findAllRulesAfter(after = user3Rule, size = 100) } returns emptyList()
        every { passwordLifeCycleExecutor.execute(any()) } just runs

        uut.execute()

        verify(exactly = 1) { passwordLifeCycleExecutor.execute(user1Rule) }
        verify(exactly = 1) { passwordLifeCycleExecutor.execute(user2Rule) }
        verify(exactly = 1) { passwordLifeCycleExecutor.execute(user3Rule) }
    }

    @Test
    fun `when no rules are processed`() {
        every { passwordLifeCycleRepository.findAllRulesAfter(after = null, size = 100) } returns emptyList()

        uut.execute()

        verify(exactly = 0) { passwordLifeCycleExecutor.execute(any()) }
    }

    @Test
    fun `when a rule fails the other rules are still processed`() {
        every { passwordLifeCycleRepository.findAllRulesAfter(after = null, size = 100) } returns listOf(user1Rule, user2Rule)
        every { passwordLifeCycleRepository.findAllRulesAfter(after = user2Rule, size = 100) } returns emptyList()
        every { passwordLifeCycleExecutor.execute(user1Rule) } throws RuntimeException("boom")
        every { passwordLifeCycleExecutor.execute(user2Rule) } just runs

        uut.execute()

        verify(exactly = 1) { passwordLifeCycleExecutor.execute(user2Rule) }
        verify(exactly = 0) { passwordLifeCycleRepository.delete(any(), any()) }
    }

    @Test
    fun `when the account of a rule does not exist the rule is removed and the other rules are still processed`() {
        every { passwordLifeCycleRepository.findAllRulesAfter(after = null, size = 100) } returns listOf(user1Rule, user2Rule)
        every { passwordLifeCycleRepository.findAllRulesAfter(after = user2Rule, size = 100) } returns emptyList()
        every { passwordLifeCycleExecutor.execute(user1Rule) } throws AccountNotFoundException("missing")
        every { passwordLifeCycleExecutor.execute(user2Rule) } just runs
        every { passwordLifeCycleRepository.delete(user1Rule.userName, user1Rule.action) } returns 1

        uut.execute()

        verify { passwordLifeCycleRepository.delete(user1Rule.userName, user1Rule.action) }
        verify(exactly = 1) { passwordLifeCycleExecutor.execute(user2Rule) }
    }

    @Test
    fun `the log names an account by the hash of its username only`() {
        val failing = passwordLifeCycleRule.copy(userName = "a.failing@email.com")
        val missing = passwordLifeCycleRule.copy(userName = "a.missing@email.com")
        every { passwordLifeCycleRepository.findAllRulesAfter(after = null, size = 100) } returns listOf(failing, missing)
        every { passwordLifeCycleRepository.findAllRulesAfter(after = missing, size = 100) } returns emptyList()
        every { passwordLifeCycleExecutor.execute(failing) } throws
                IllegalStateException("Key (username)=(${failing.userName}) is wrong")
        every { passwordLifeCycleExecutor.execute(missing) } throws AccountNotFoundException("no ${missing.userName}")
        every { passwordLifeCycleRepository.delete(missing.userName, missing.action) } returns 1

        uut.execute()

        val lines = log.list.map { it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains(failing.userName.toSha256()))
        assertTrue(lines[0].contains("IllegalStateException"))
        assertTrue(lines[1].contains(missing.userName.toSha256()))
        assertTrue(lines.none { it.contains("@email.com") })
    }

    @Test
    fun `a failure is logged with its root cause and the SQLState of the database, never a message`() {
        val userName = "a.failing@email.com"
        val secret = "Key (username)=($userName) is wrong"
        val duplicate = passwordLifeCycleRule.copy(userName = "user_1")
        val unreachable = passwordLifeCycleRule.copy(userName = "user_2")
        val other = passwordLifeCycleRule.copy(userName = "user_3")
        every { passwordLifeCycleRepository.findAllRulesAfter(after = null, size = 100) } returns
                listOf(duplicate, unreachable, other)
        every { passwordLifeCycleRepository.findAllRulesAfter(after = other, size = 100) } returns emptyList()
        every { passwordLifeCycleExecutor.execute(duplicate) } throws
                IllegalStateException(secret, SQLException(secret, "23505"))
        every { passwordLifeCycleExecutor.execute(unreachable) } throws
                IllegalStateException(secret, SQLException(secret, "08001", ConnectException(secret)))
        every { passwordLifeCycleExecutor.execute(other) } throws IllegalArgumentException(secret)

        uut.execute()

        val lines = log.list.map { it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        assertTrue(lines[0].endsWith("failed: java.lang.IllegalStateException, root cause java.sql.SQLException, SQLState 23505"))
        assertTrue(lines[1].endsWith("root cause java.net.ConnectException, SQLState 08001"))
        assertTrue(lines[2].endsWith("root cause java.lang.IllegalArgumentException, SQLState none"))
        assertTrue(lines.none { it.contains(userName) })
    }
}
