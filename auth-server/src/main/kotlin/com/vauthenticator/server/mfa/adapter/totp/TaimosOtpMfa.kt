package com.vauthenticator.server.mfa.adapter.totp

import com.j256.twofactorauth.TimeBasedOneTimePasswordUtil
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.platform.extensions.decoder
import com.vauthenticator.server.keys.domain.KeyDecrypter
import com.vauthenticator.server.keys.domain.KeyPurpose
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.mfa.domain.MfaAccountMethodsRepository
import com.vauthenticator.server.mfa.domain.MfaChallenge
import com.vauthenticator.server.mfa.domain.MfaException
import com.vauthenticator.server.mfa.domain.MfaMethod
import com.vauthenticator.server.mfa.domain.MfaSecret
import com.vauthenticator.server.mfa.domain.OtpMfa
import com.vauthenticator.server.mfa.domain.WrongMfaCodeException
import org.apache.commons.codec.binary.Hex

class TaimosOtpMfa(
    private val keyDecrypter: KeyDecrypter,
    private val keyRepository: KeyRepository,
    private val mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    private val codeLength: Int,
    timeToLiveInSeconds: Int
) : OtpMfa {
    private val tokenTimeWindow: Int = timeToLiveInSeconds
    private val tokenTimeWindowMillis: Long = (tokenTimeWindow * 1000).toLong()


    override fun generateSecretKeyFor(account: Account, mfaMethod: MfaMethod, mfaChannel: String): MfaSecret {
        return mfaAccountMethodsRepository.findBy(account.email, mfaMethod, mfaChannel)
            ?.let { mfaAccountMethod -> keyRepository.keyFor(mfaAccountMethod.key, KeyPurpose.MFA) }
            ?.let { encryptedSecret -> keyDecrypter.decryptKey(encryptedSecret.dataKey.encryptedPrivateKeyAsString()) }
            ?.let { decryptKeyAsByteArray -> Hex.encodeHexString(decoder.decode(decryptKeyAsByteArray)) }
            ?.let { decryptedKey -> MfaSecret(decryptedKey) }
            ?: throw MfaException("No secret key found for account ${account.email} with method ${mfaMethod.name} and channel $mfaChannel")
    }

    override fun getTOTPCode(secretKey: MfaSecret): MfaChallenge {
        return MfaChallenge(
            TimeBasedOneTimePasswordUtil.generateNumberStringHex(
                secretKey.content(),
                System.currentTimeMillis(),
                tokenTimeWindow,
                codeLength
            )
        )
    }

    override fun verify(account: Account, mfaMethod: MfaMethod, mfaChannel: String, optCode: MfaChallenge) {
        val mfaSecret = generateSecretKeyFor(account, mfaMethod, mfaChannel)
        // a code that is not a number cannot match; any other failure here is not about the code
        val code = optCode.content().toIntOrNull()
            ?: throw WrongMfaCodeException("Customer Code does not match with system code")
        val validated =
            TimeBasedOneTimePasswordUtil.validateCurrentNumberHex(
                mfaSecret.content(),
                code,
                tokenTimeWindowMillis,
                System.currentTimeMillis(),
                tokenTimeWindow,
                codeLength
            )
        if (!validated) {
            throw WrongMfaCodeException("Customer Code does not match with system code")
        }
    }

}
