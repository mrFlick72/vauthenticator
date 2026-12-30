package com.vauthenticator.identity.password.domain.lifecycle

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleActionAppliedEvent
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.holding
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.platform.extensions.toSha256
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-12-20T10:15:30Z")
private val NOW_DATE_TIME = LocalDateTime.of(2026, 12, 20, 10, 15, 30)

@ExtendWith(MockKExtension::class)
abstract class AbstractPasswordLifeCycleStrategyTest {

    val clock: Clock = Clock.fixed(NOW, ZoneOffset.UTC)

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var passwordLifeCycleRepository: PasswordLifeCycleRepository

    @MockK
    lateinit var eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>

    lateinit var uut: PasswordLifeCycleStrategy

    @BeforeEach
    fun setUp() {
        uut = BasePasswordLifeCycleStrategy(
            clock,
            accountRepository,
            accountAdministrationFor(notAnAdministrator),
            passwordLifeCycleRepository,
            eventsDispatcher,
            initImplementation()
        )
        every { passwordLifeCycleRepository.updateLastEvaluationDate(any(), any()) } just runs
        every { passwordLifeCycleRepository.delete(any(), any()) } returns 1
    }

    abstract fun initImplementation(): PasswordLifeCycleStrategyImplementation
    abstract fun passwordLifeCycleRuleAction(): PasswordLifeCycleAction
    abstract fun accountWithoutActionInEffect(): Account
    abstract fun accountWithActionApplied(account: Account): Account

    private fun ruleCreatedAt(creationDate: LocalDateTime) = PasswordLifeCycleRule(
        anAccount().username,
        interval = Duration.ofDays(1),
        creationDate = creationDate,
        lastEvaluationDate = null,
        action = passwordLifeCycleRuleAction()
    )

    @Test
    fun `when a due rule is executed the action is applied and an event is published`() {
        val account = accountWithoutActionInEffect()
        val rule = ruleCreatedAt(NOW_DATE_TIME.minusDays(6))
        val event = slot<VAuthenticatorEvent>()
        val written = accountRepository.holding(account.username, account)
        every { eventsDispatcher.dispatch(capture(event)) } just runs

        uut.execute(rule)

        assertEquals(listOf(accountWithActionApplied(account)), written)
        assertTrue(event.captured is PasswordLifeCycleActionAppliedEvent)
        assertEquals(account.username, event.captured.principal)
        assertEquals("vauthenticator-system", event.captured.clientId)
        assertEquals(NOW, event.captured.timeStamp)
        assertEquals(passwordLifeCycleRuleAction(), event.captured.payload)
        verifyRuleAdvanced(rule)
        assertTrue(uut.canHandle(rule))
    }

    @Test
    fun `when a due rule finds the action already in effect nothing is changed or published but the rule advances`() {
        val account = accountWithActionApplied(accountWithoutActionInEffect())
        val rule = ruleCreatedAt(NOW_DATE_TIME.minusDays(6))
        val written = accountRepository.holding(account.username, account)

        uut.execute(rule)

        assertEquals(listOf(account), written)
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
        verifyRuleAdvanced(rule)
    }

    @Test
    fun `when a rule is not due nothing happens`() {
        val account = accountWithoutActionInEffect()
        val rule = ruleCreatedAt(NOW_DATE_TIME)
        every { accountRepository.accountFor(account.username) } returns account
        val log = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger(BasePasswordLifeCycleStrategy::class.java) as Logger
        logger.addAppender(log)

        try {
            uut.execute(rule)
        } finally {
            logger.detachAppender(log)
        }

        verify(exactly = 0) { accountRepository.update(any(), any()) }
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
        verify(exactly = 0) { passwordLifeCycleRepository.updateLastEvaluationDate(any(), any()) }
        verify(exactly = 0) { passwordLifeCycleRepository.delete(any(), any()) }
        val line = log.list.single().formattedMessage
        assertTrue(line.contains(account.username.toSha256()))
        assertFalse(line.contains(account.username))
    }

    @Test
    fun `when the update fails nothing is published and the rule does not advance`() {
        val rule = ruleCreatedAt(NOW_DATE_TIME.minusDays(6))
        every { accountRepository.update(rule.userName, any()) } throws IllegalStateException()

        assertThrows<IllegalStateException> { uut.execute(rule) }

        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
        verify(exactly = 0) { passwordLifeCycleRepository.updateLastEvaluationDate(any(), any()) }
        verify(exactly = 0) { passwordLifeCycleRepository.delete(any(), any()) }
    }

    @Test
    fun `when the account of a due rule does not exist`() {
        val rule = ruleCreatedAt(NOW_DATE_TIME.minusDays(6))
        accountRepository.holding(rule.userName, null)

        assertThrows<AccountNotFoundException> { uut.execute(rule) }
        verify(exactly = 0) { eventsDispatcher.dispatch(any()) }
    }

    @Test
    fun `when the account of a rule that is not due does not exist`() {
        val rule = ruleCreatedAt(NOW_DATE_TIME)
        every { accountRepository.accountFor(rule.userName) } returns null

        assertThrows<AccountNotFoundException> { uut.execute(rule) }
    }

    // the job has no caller: it could not pass a check that asks for an Administrator
    @Test
    fun `a rule applies to an administrator account`() {
        val account = accountWithoutActionInEffect().copy(authorities = setOf(Role.adminRole().name))
        val written = accountRepository.holding(account.username, account)
        every { eventsDispatcher.dispatch(any()) } just runs

        uut.execute(ruleCreatedAt(NOW_DATE_TIME.minusDays(6)))

        assertEquals(listOf(accountWithActionApplied(account)), written)
    }

    private fun verifyRuleAdvanced(rule: PasswordLifeCycleRule) {
        if (rule.action.oneShot) {
            verify { passwordLifeCycleRepository.delete(rule.userName, rule.action) }
            verify(exactly = 0) { passwordLifeCycleRepository.updateLastEvaluationDate(any(), any()) }
        } else {
            verify { passwordLifeCycleRepository.updateLastEvaluationDate(rule, NOW_DATE_TIME) }
            verify(exactly = 0) { passwordLifeCycleRepository.delete(any(), any()) }
        }
    }
}
