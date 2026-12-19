package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.support.RecordingEventsDispatcher
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.server.mfa.domain.MfaMethodsEnrollment
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.support.A_CLIENT_APP_ID
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.ticket.domain.TicketId
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@ExtendWith(MockKExtension::class)
internal class IssueEmailVerificationChallengeTest {

    @MockK
    lateinit var clientAccountRepository: ClientApplicationRepository

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var mfaMethodsEnrollment: MfaMethodsEnrollment

    private val eventsDispatcher = RecordingEventsDispatcher()
    private val dispatched = eventsDispatcher.dispatched
    private val now = Instant.parse("2026-12-19T10:00:00Z")

    private lateinit var underTest: IssueEmailVerificationChallenge

    @BeforeEach
    fun setup() {
        underTest = IssueEmailVerificationChallenge(
            accountRepository,
            mfaMethodsEnrollment,
            eventsDispatcher,
            "https://vauthenticator.com",
            Clock.fixed(now, ZoneOffset.UTC),
            Duration.ofHours(24)
        )
    }

    @Test
    internal fun `an email verification challenge is issued with its link, valid as long as its ticket`() {
        val account = anAccount()
        val ticketId = TicketId("A_TICKET")

        every { accountRepository.accountFor(account.email) } returns account
        every { mfaMethodsEnrollment.enrollForEmailVerification(account.email) } returns ticketId

        underTest.issueFor(account.email)

        val event = dispatched.single() as EmailVerificationChallengeIssuedEvent
        Assertions.assertEquals(account.email, event.principal)
        Assertions.assertEquals(now, event.timeStamp)
        Assertions.assertEquals(
            EmailVerificationChallenge(
                account.profile(),
                "https://vauthenticator.com/email-verify/A_TICKET",
                now.plus(Duration.ofHours(24))
            ),
            event.payload
        )
    }

    @Test
    internal fun `an account with an already verified email gets its email associated instead of a verification mail`() {
        val account = anAccount().copy(emailVerified = true)

        every { accountRepository.accountFor(account.email) } returns account
        every { mfaMethodsEnrollment.associateVerifiedEmail(account.email) } just runs

        underTest.issueFor(account.email)

        verify { mfaMethodsEnrollment.associateVerifiedEmail(account.email) }
        verify(exactly = 0) { mfaMethodsEnrollment.enrollForEmailVerification(any()) }
        Assertions.assertTrue(dispatched.isEmpty())
    }

    @Test
    internal fun `when account does not exist`() {
        val email = "anemail@test.com"
        val clientAppId = ClientAppId(A_CLIENT_APP_ID)
        val clientApplication = aClientApp(clientAppId).copy(scopes = Scopes.from(Scope.MAIL_VERIFY))

        every { clientAccountRepository.findOne(clientAppId) } returns clientApplication
        every { accountRepository.accountFor(email) } returns null

        Assertions.assertThrows(AccountNotFoundException::class.java) {
            underTest.issueFor(email)
        }
    }

}
