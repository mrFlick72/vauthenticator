package com.vauthenticator.identity.password.api

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountPattern
import com.vauthenticator.identity.password.domain.lifecycle.InvalidPasswordLifeCycleIntervalException
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction.ACCOUNT_LOCK
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction.PASSWORD_RESET
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleBulkOutcome
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleRules
import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.SecurityFixture.m2mPrincipalFor
import com.vauthenticator.identity.support.SecurityFixture.principalFor
import com.vauthenticator.identity.support.VAUTHENTICATOR_ADMIN
import com.vauthenticator.identity.support.passwordLifeCycleRule
import com.vauthenticator.identity.config.ApiExceptionAdvice
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.support.SecurityFixture.principalWithClaims
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.slf4j.LoggerFactory
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup
import java.time.Duration

private const val RULES_PATH = "/api/admin/accounts/$EMAIL/password/lifecycle"
private const val LOCK_RULE_PATH = "$RULES_PATH/ACCOUNT_LOCK"
private const val BULK_RESET_PATH = "/api/admin/accounts/password/lifecycle/PASSWORD_RESET/bulk"

@ExtendWith(MockKExtension::class)
class PasswordLifeCycleEndPointTest {

    lateinit var mokMvc: MockMvc

    @MockK
    lateinit var passwordLifeCycleRules: PasswordLifeCycleRules

    private val editor = m2mPrincipalFor("m2m", listOf("admin:password-lifecycle-editor"))
    private val notAnEditor = m2mPrincipalFor("m2m", listOf("admin:whatever"))

    @BeforeEach
    fun setUp() {
        mokMvc = standaloneSetup(
            PasswordLifeCycleEndPoint(
                ApiPermissions(),
                passwordLifeCycleRules
            )
        ).setControllerAdvice(ApiExceptionAdvice())
            .build()
    }

    @Test
    fun `when a rule is registered`() {
        every { passwordLifeCycleRules.register(EMAIL, ACCOUNT_LOCK, Duration.ofDays(90)) } just runs

        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 7776000}""")
        ).andExpect(status().isNoContent)

        verify { passwordLifeCycleRules.register(EMAIL, ACCOUNT_LOCK, Duration.ofDays(90)) }
    }

    @Test
    fun `when a rule is registered for an unknown account`() {
        every { passwordLifeCycleRules.register(EMAIL, ACCOUNT_LOCK, Duration.ofDays(90)) } throws
                AccountNotFoundException("missing")

        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 7776000}""")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `when a rule is registered with an interval beyond the supported date range`() {
        every { passwordLifeCycleRules.register(EMAIL, ACCOUNT_LOCK, Duration.ofSeconds(Long.MAX_VALUE)) } throws
                InvalidPasswordLifeCycleIntervalException("out of range")

        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 9223372036854775807}""")
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `when a rule is registered with a non positive interval`() {
        every { passwordLifeCycleRules.register(EMAIL, ACCOUNT_LOCK, Duration.ZERO) } throws
                InvalidPasswordLifeCycleIntervalException("not positive")

        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 0}""")
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `when a rule is registered with an interval that is not a number of seconds`() {
        listOf("""{"intervalSeconds": "P90D"}""", """{"intervalSeconds": "90 days"}""", """{"intervalSeconds": null}""", """{}""").forEach { body ->
            mokMvc.perform(
                put(LOCK_RULE_PATH)
                    .principal(editor)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            ).andExpect(status().isBadRequest)
        }

        verify(exactly = 0) { passwordLifeCycleRules.register(any(), any(), any()) }
    }

    @Test
    fun `when a rule is registered for an unknown action`() {
        mokMvc.perform(
            put("$RULES_PATH/WHATEVER")
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 7776000}""")
        ).andExpect(status().isBadRequest)

        verify(exactly = 0) { passwordLifeCycleRules.register(any(), any(), any()) }
    }

    @Test
    fun `when a rule is registered without the editor scope`() {
        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(notAnEditor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 7776000}""")
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { passwordLifeCycleRules.register(any(), any(), any()) }
    }

    @Test
    fun `when the rules of an account are retrieved`() {
        every { passwordLifeCycleRules.rulesFor(EMAIL) } returns listOf(passwordLifeCycleRule)

        mokMvc.perform(get(RULES_PATH).principal(editor))
            .andExpect(status().isOk)
            .andExpect(
                content().json(
                    """
                    [{
                      "action": "PASSWORD_RESET",
                      "intervalSeconds": 3600,
                      "creationDate": "2026-10-01T10:00",
                      "lastEvaluationDate": null,
                      "nextEvaluationDate": "2026-10-01T11:00"
                    }]
                    """
                )
            )
    }

    @Test
    fun `when the rules of an account are retrieved without the editor scope`() {
        mokMvc.perform(get(RULES_PATH).principal(notAnEditor))
            .andExpect(status().isForbidden)

        verify(exactly = 0) { passwordLifeCycleRules.rulesFor(any()) }
    }

    @Test
    fun `when a rule is removed`() {
        every { passwordLifeCycleRules.remove(EMAIL, ACCOUNT_LOCK) } just runs

        mokMvc.perform(delete(LOCK_RULE_PATH).principal(editor))
            .andExpect(status().isNoContent)

        verify { passwordLifeCycleRules.remove(EMAIL, ACCOUNT_LOCK) }
    }

    @Test
    fun `when a rule is removed without the editor scope`() {
        mokMvc.perform(delete(LOCK_RULE_PATH).principal(notAnEditor))
            .andExpect(status().isForbidden)

        verify(exactly = 0) { passwordLifeCycleRules.remove(any(), any()) }
    }

    @Test
    fun `when a rule is registered for every account matching a pattern`() {
        every { passwordLifeCycleRules.registerAll(AccountPattern("*@gmail.com"), PASSWORD_RESET, Duration.ofDays(90)) } returns PasswordLifeCycleBulkOutcome(applied = 1342, skipped = 0)

        mokMvc.perform(
            post(BULK_RESET_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountPattern": "*@gmail.com", "intervalSeconds": 7776000}""")
        )
            .andExpect(status().isOk)
            .andExpect(content().json("""{"matchedAccounts": 1342}"""))
    }

    @Test
    fun `when a rule is registered for a pattern skipping some accounts the response says only that it was partly applied`() {
        every { passwordLifeCycleRules.registerAll(AccountPattern("*@gmail.com"), PASSWORD_RESET, Duration.ofDays(90)) } returns PasswordLifeCycleBulkOutcome(applied = 1342, skipped = 2)

        mokMvc.perform(
            post(BULK_RESET_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountPattern": "*@gmail.com", "intervalSeconds": 7776000}""")
        )
            .andExpect(status().isMultiStatus)
            .andExpect(content().json("""{"matchedAccounts": 1342}""", JsonCompareMode.STRICT))
    }

    @Test
    fun `when a rule is registered for a pattern with an invalid body`() {
        listOf(
            """{"intervalSeconds": 7776000}""",
            """{"accountPattern": "  ", "intervalSeconds": 7776000}""",
            """{"accountPattern": "*@gmail.com"}""",
        ).forEach { body ->
            mokMvc.perform(
                post(BULK_RESET_PATH)
                    .principal(editor)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            ).andExpect(status().isBadRequest)
        }

        verify(exactly = 0) { passwordLifeCycleRules.registerAll(any(), any(), any()) }
    }

    @Test
    fun `when a rule is registered for a pattern without the editor scope`() {
        mokMvc.perform(
            post(BULK_RESET_PATH)
                .principal(notAnEditor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountPattern": "*", "intervalSeconds": 7776000}""")
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { passwordLifeCycleRules.registerAll(any(), any(), any()) }
    }

    @Test
    fun `when the rules of every account matching a pattern are removed`() {
        every { passwordLifeCycleRules.removeAll(AccountPattern("*@gmail.com"), PASSWORD_RESET) } returns PasswordLifeCycleBulkOutcome(applied = 12, skipped = 0)

        mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", "*@gmail.com").principal(editor))
            .andExpect(status().isOk)
            .andExpect(content().json("""{"matchedAccounts": 12}"""))
    }

    @Test
    fun `when the rules matching a pattern are removed skipping some accounts the response says only that it was partly applied`() {
        every { passwordLifeCycleRules.removeAll(AccountPattern("*@gmail.com"), PASSWORD_RESET) } returns PasswordLifeCycleBulkOutcome(applied = 12, skipped = 1)

        mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", "*@gmail.com").principal(editor))
            .andExpect(status().isMultiStatus)
            .andExpect(content().json("""{"matchedAccounts": 12}""", JsonCompareMode.STRICT))
    }

    @Test
    fun `when a rule is registered for an administrator account by a caller that is not an administrator`() {
        every { passwordLifeCycleRules.register(EMAIL, ACCOUNT_LOCK, Duration.ofDays(90)) } throws AdministrationRequiredException("only an administrator can do this")

        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(editor)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 7776000}""")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `when a rule is removed from an administrator account by a caller that is not an administrator`() {
        every { passwordLifeCycleRules.remove(EMAIL, ACCOUNT_LOCK) } throws AdministrationRequiredException("only an administrator can do this")

        mokMvc.perform(delete(LOCK_RULE_PATH).principal(editor))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `when the rules matching a pattern are removed without a pattern`() {
        mokMvc.perform(delete(BULK_RESET_PATH).principal(editor))
            .andExpect(status().isBadRequest)

        mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", " ").principal(editor))
            .andExpect(status().isBadRequest)

        verify(exactly = 0) { passwordLifeCycleRules.removeAll(any(), any()) }
    }

    @Test
    fun `when the rules matching a pattern are removed without the editor scope`() {
        mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", "*").principal(notAnEditor))
            .andExpect(status().isForbidden)

        verify(exactly = 0) { passwordLifeCycleRules.removeAll(any(), any()) }
    }

    @Test
    fun `when a rule is registered is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        mokMvc.perform(
            put(LOCK_RULE_PATH)
                .principal(sessionUser)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"intervalSeconds": 7776000}""")
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { passwordLifeCycleRules.register(any(), any(), any()) }
    }

    @Test
    fun `when the rules of an account are retrieved is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        mokMvc.perform(get(RULES_PATH).principal(sessionUser))
            .andExpect(status().isUnauthorized)

        verify(exactly = 0) { passwordLifeCycleRules.rulesFor(any()) }
    }

    @Test
    fun `when a rule is removed is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        mokMvc.perform(delete(LOCK_RULE_PATH).principal(sessionUser))
            .andExpect(status().isUnauthorized)

        verify(exactly = 0) { passwordLifeCycleRules.remove(any(), any()) }
    }

    @Test
    fun `when a rule is registered for a pattern is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        mokMvc.perform(
            post(BULK_RESET_PATH)
                .principal(sessionUser)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountPattern": "*", "intervalSeconds": 7776000}""")
        ).andExpect(status().isUnauthorized)

        verify(exactly = 0) { passwordLifeCycleRules.registerAll(any(), any(), any()) }
    }

    @Test
    fun `when the rules matching a pattern are removed is unauthorized for a session user`() {
        val sessionUser = principalFor(EMAIL, listOf(VAUTHENTICATOR_ADMIN))
        mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", "*").principal(sessionUser))
            .andExpect(status().isUnauthorized)

        verify(exactly = 0) { passwordLifeCycleRules.removeAll(any(), any()) }
    }

    @Test
    fun `an administrator needs no editor scope`() {
        every { passwordLifeCycleRules.rulesFor(EMAIL) } returns emptyList()

        mokMvc.perform(get(RULES_PATH).principal(principalFor("m2m", EMAIL, scopes = listOf("admin:full-access"))))
            .andExpect(status().isOk)
    }

    @Test
    fun `a token that names no client app changes nothing for a pattern`() {
        val noClientApp = principalWithClaims(mapOf("scope" to listOf("admin:password-lifecycle-editor")))

        mokMvc.perform(
            post(BULK_RESET_PATH)
                .principal(noClientApp)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"accountPattern": "*", "intervalSeconds": 7776000}""")
        ).andExpect(status().isUnauthorized)
        mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", "*").principal(noClientApp))
            .andExpect(status().isUnauthorized)

        verify(exactly = 0) { passwordLifeCycleRules.registerAll(any(), any(), any()) }
        verify(exactly = 0) { passwordLifeCycleRules.removeAll(any(), any()) }
    }

    // a pattern without a * is an email
    @Test
    fun `the warning for skipped accounts does not show the pattern`() {
        val log = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger(PasswordLifeCycleEndPoint::class.java) as Logger
        logger.addAppender(log)
        every { passwordLifeCycleRules.removeAll(AccountPattern(EMAIL), PASSWORD_RESET) } returns
                PasswordLifeCycleBulkOutcome(applied = 0, skipped = 1)

        try {
            mokMvc.perform(delete(BULK_RESET_PATH).param("accountPattern", EMAIL).principal(editor))
                .andExpect(status().isMultiStatus)
        } finally {
            logger.detachAppender(log)
        }

        val line = log.list.single().formattedMessage
        assertTrue(line.contains("m2m"))
        assertTrue(line.contains("skipped 1"))
        assertFalse(line.contains(EMAIL))
    }
}
