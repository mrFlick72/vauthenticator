package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.support.MfaFixture.account
import com.vauthenticator.server.support.MfaFixture.associatedMfaAccountMethod
import com.vauthenticator.server.support.MfaFixture.challenge
import com.vauthenticator.server.support.MfaFixture.email
import com.vauthenticator.server.support.MfaFixture.keyId
import com.vauthenticator.server.support.MfaFixture.mfaDeviceId
import com.vauthenticator.server.support.MfaFixture.notAssociatedMfaAccountMethod
import com.vauthenticator.server.support.MfaFixture.userName
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
@ExtendWith(MockKExtension::class)
class OtpMfaVerifierWithDefaultMfaDeviceTest {

    @MockK
    lateinit var associateVerifiedEmail: AssociateVerifiedEmail

    @MockK
    lateinit var accountHolders: AccountHolders

    @MockK
    lateinit var mfaAccountMethodsRepository: MfaAccountMethodsRepository

    @MockK
    lateinit var otpMfa: OtpMfa

    lateinit var underTest: MfaVerifier

    @BeforeEach
    fun setUp() {
        underTest = OtpMfaVerifier(accountHolders, otpMfa, mfaAccountMethodsRepository, associateVerifiedEmail)
        every { associateVerifiedEmail.execute(any()) } just runs
    }

    @Test
    fun `when associated mfa challenge is successfully verified with default mfa device`() {
        val challenge = MfaChallenge("AN_MFA_CHALLENGE")

        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns mfaDeviceId
        every { mfaAccountMethodsRepository.findBy(mfaDeviceId) } returns
            MfaAccountMethod(
                userName,
                mfaDeviceId, keyId, MfaMethod.EMAIL_MFA_METHOD, email, true
            )
        every { mfaAccountMethodsRepository.findBy(userName, MfaMethod.EMAIL_MFA_METHOD, email) } returns associatedMfaAccountMethod(
            userName,
            email,
            MfaMethod.EMAIL_MFA_METHOD
        )
        every { accountHolders.find(userName) } returns account
        every { otpMfa.verify(account, MfaMethod.EMAIL_MFA_METHOD, email, challenge) } just runs

        underTest.verifyAssociatedMfaChallengeFor(userName, challenge)

        verify { mfaAccountMethodsRepository.getDefaultDevice(userName) }
        verify { mfaAccountMethodsRepository.findBy(mfaDeviceId) }
        verify { accountHolders.find(userName) }
        verify { otpMfa.verify(account, MfaMethod.EMAIL_MFA_METHOD, email, challenge) }

    }

    @Test
    fun `when not associated mfa challenge fails on verification with default mfa device`() {
        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns mfaDeviceId
        every { mfaAccountMethodsRepository.findBy(mfaDeviceId) } returns
            MfaAccountMethod(
                userName,
                mfaDeviceId, keyId, MfaMethod.EMAIL_MFA_METHOD, email, false
            )
        every { mfaAccountMethodsRepository.findBy(userName, MfaMethod.EMAIL_MFA_METHOD, email) } returns notAssociatedMfaAccountMethod(
            userName,
            email,
            MfaMethod.EMAIL_MFA_METHOD
        )
        every { accountHolders.find(userName) } returns account
        every { otpMfa.verify(account, MfaMethod.EMAIL_MFA_METHOD, email, challenge) } just runs

        assertThrows(UnAssociatedMfaVerificationException::class.java) {
            underTest.verifyAssociatedMfaChallengeFor(
                userName,
                challenge
            )
        }

        verify { mfaAccountMethodsRepository.getDefaultDevice(userName) }
        verify { mfaAccountMethodsRepository.findBy(mfaDeviceId) }
    }

    @Test
    fun `when associated mfa challenge fails on verification with default mfa device`() {
        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns mfaDeviceId
        every { mfaAccountMethodsRepository.findBy(mfaDeviceId) } returns associatedMfaAccountMethod(
            userName,
            email,
            MfaMethod.EMAIL_MFA_METHOD
        )
        every { accountHolders.find(account.email) } returns account
        every { otpMfa.verify(account, MfaMethod.EMAIL_MFA_METHOD, email, challenge) } throws MfaException("")
        every { mfaAccountMethodsRepository.findBy(userName, MfaMethod.EMAIL_MFA_METHOD, email) } returns associatedMfaAccountMethod(
            userName,
            email,
            MfaMethod.EMAIL_MFA_METHOD
        )
        assertThrows(MfaException::class.java) {
            underTest.verifyAssociatedMfaChallengeFor(
                userName,
                challenge
            )
        }

        verify { mfaAccountMethodsRepository.getDefaultDevice(userName) }
        verify { mfaAccountMethodsRepository.findBy(mfaDeviceId) }
        verify { accountHolders.find(account.email) }
        verify { otpMfa.verify(account, MfaMethod.EMAIL_MFA_METHOD, email, challenge) }
    }

    @Test
    fun `the verified email is associated before the device to verify is looked for`() {
        every { accountHolders.find(userName) } returns account
        every { mfaAccountMethodsRepository.getDefaultDevice(userName) } returns mfaDeviceId
        every { mfaAccountMethodsRepository.findBy(mfaDeviceId) } returns
                associatedMfaAccountMethod(userName, email, MfaMethod.EMAIL_MFA_METHOD)
        every { otpMfa.verify(account, MfaMethod.EMAIL_MFA_METHOD, email, challenge) } just runs

        underTest.verifyAssociatedMfaChallengeFor(userName, challenge)
        underTest.verifyAssociatedMfaChallengeFor(userName, mfaDeviceId, challenge)

        verifyOrder {
            associateVerifiedEmail.execute(account)
            mfaAccountMethodsRepository.getDefaultDevice(userName)
            associateVerifiedEmail.execute(account)
            mfaAccountMethodsRepository.findBy(mfaDeviceId)
        }
    }
}
