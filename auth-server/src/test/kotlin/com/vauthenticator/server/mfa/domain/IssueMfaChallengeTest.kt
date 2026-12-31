package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.support.RecordingEventsDispatcher
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.MfaChallengeIssuedEvent
import com.vauthenticator.server.support.MfaFixture.account
import com.vauthenticator.server.support.MfaFixture.accountWithPhone
import com.vauthenticator.server.support.MfaFixture.associatedMfaAccountMethod
import com.vauthenticator.server.support.MfaFixture.challenge
import com.vauthenticator.server.support.MfaFixture.email
import com.vauthenticator.server.support.MfaFixture.formattedPhone
import com.vauthenticator.server.support.MfaFixture.mfaDeviceId
import com.vauthenticator.server.support.MfaFixture.mfaSecret
import com.vauthenticator.server.support.MfaFixture.userName
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.stream.Stream


@ExtendWith(MockKExtension::class)
class IssueMfaChallengeTest {

    @MockK
    lateinit var otp: OtpMfa

    @MockK
    lateinit var accountHolders: AccountHolders

    private val eventsDispatcher = RecordingEventsDispatcher()
    private val dispatched = eventsDispatcher.dispatched
    private val now = Instant.parse("2026-12-19T10:00:00Z")

    @MockK
    lateinit var mfaAccountMethodsRepository: MfaAccountMethodsRepository

    @MockK
    lateinit var associateVerifiedEmail: AssociateVerifiedEmail

    lateinit var uut: IssueMfaChallenge

    @BeforeEach
    fun setUp() {
        uut = IssueMfaChallenge(
            accountHolders,
            otp,
            eventsDispatcher,
            mfaAccountMethodsRepository,
            Clock.fixed(now, ZoneOffset.UTC),
            Duration.ofSeconds(600),
            associateVerifiedEmail
        )
        every { associateVerifiedEmail.execute(any()) } just runs
    }

    @ParameterizedTest
    @MethodSource("testArgumentProvider")
    fun `when a otp is sent via a defined mfa device`(
        mfaChannel: String,
        mfaMethod: MfaMethod,
        testAccount: AccountHolder
    ) {
        testSetup(mfaChannel, mfaMethod, testAccount)

        uut.issueFor(userName, mfaDeviceId)

        assertChallengeIssued(mfaChannel, mfaMethod, testAccount)
    }

    @ParameterizedTest
    @MethodSource("testArgumentProvider")
    fun `when a otp is sent via the default mfa enrolled device`(
        mfaChannel: String,
        mfaMethod: MfaMethod,
        testAccount: AccountHolder
    ) {
        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns mfaDeviceId
        testSetup(mfaChannel, mfaMethod, testAccount)

        uut.issueFor(userName)

        assertChallengeIssued(mfaChannel, mfaMethod, testAccount)
    }

    @Test
    fun `when the account of the device is not there anymore no otp is sent`() {
        every { mfaAccountMethodsRepository.findBy(mfaDeviceId) } returns associatedMfaAccountMethod(
            userName, email, MfaMethod.EMAIL_MFA_METHOD
        )
        every { accountHolders.find(userName) } returns null

        val notFound = assertThrows(AccountNotFoundException::class.java) { uut.issueFor(userName, mfaDeviceId) }

        assertFalse(notFound.message!!.contains(userName))
        assertTrue(dispatched.isEmpty())
    }

    @Test
    fun `the verified email is associated before the device of the challenge is looked for`() {
        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns mfaDeviceId
        testSetup(email, MfaMethod.EMAIL_MFA_METHOD, account)

        uut.issueFor(userName)
        uut.issueFor(userName, mfaDeviceId)

        verifyOrder {
            associateVerifiedEmail.execute(account)
            mfaAccountMethodsRepository.getDefaultDevice(userName)
            associateVerifiedEmail.execute(account)
            mfaAccountMethodsRepository.findBy(mfaDeviceId)
        }
    }

    @Test
    fun `without a default device, or an account, no otp is sent`() {
        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns null
        every { accountHolders.find(userName) } returnsMany listOf(account, null)

        uut.issueFor(userName)
        uut.issueFor(userName)

        assertTrue(dispatched.isEmpty())
    }

    private fun assertChallengeIssued(mfaChannel: String, mfaMethod: MfaMethod, testAccount: AccountHolder) {
        val event = dispatched.single() as MfaChallengeIssuedEvent
        assertEquals(testAccount.email, event.principal)
        assertEquals(
            IssuedMfaChallenge(testAccount.profile(), mfaMethod, mfaChannel, challenge.content(), now.plusSeconds(600)),
            event.payload
        )
    }

    private fun testSetup(
        mfaChannel: String,
        mfaMethod: MfaMethod,
        testAccount: AccountHolder
    ) {
        every { mfaAccountMethodsRepository.findBy(mfaDeviceId) } returns associatedMfaAccountMethod(
            userName,
            mfaChannel,
            mfaMethod
        )
        every { accountHolders.find(userName) } returns testAccount
        every { otp.generateSecretKeyFor(testAccount, mfaMethod, mfaChannel) } returns mfaSecret
        every { otp.getTOTPCode(mfaSecret) } returns challenge
    }

    companion object {
        @JvmStatic
        private fun testArgumentProvider(): Stream<Arguments> {
            return Stream.of(
                Arguments.of(email, MfaMethod.EMAIL_MFA_METHOD, account),
                Arguments.of(formattedPhone, MfaMethod.SMS_MFA_METHOD, accountWithPhone),
            )
        }
    }

}