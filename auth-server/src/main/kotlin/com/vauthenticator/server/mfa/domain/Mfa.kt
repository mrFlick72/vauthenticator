package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.keys.domain.Kid

data class MfaDevice(
    val userName: String,
    val mfaMethod: MfaMethod,
    val mfaChannel: String,
    val mfaDeviceId: MfaDeviceId,
    val default: Boolean,
    val associated: Boolean
)

data class MfaDeviceId(val content: String)

/**
 * Which of the account's MFA Devices a listing returns: an enrolled device is not associated until its
 * code is confirmed, and only associated devices count as a second factor.
 */
enum class MfaDeviceAssociationFilter {
    ASSOCIATED, NOT_ASSOCIATED, ALL;

    fun accepts(associated: Boolean) = when (this) {
        ASSOCIATED -> associated
        NOT_ASSOCIATED -> !associated
        ALL -> true
    }
}

@JvmInline
value class MfaSecret(private val content: String) {
    fun content() = content
}

@JvmInline
value class MfaChallenge(private val content: String) {
    fun content() = content
}

enum class MfaMethod { EMAIL_MFA_METHOD, SMS_MFA_METHOD}
data class MfaAccountMethod(
    val userName: String,
    val mfaDeviceId: MfaDeviceId,
    val key: Kid,
    val mfaMethod: MfaMethod,
    val mfaChannel: String,
    val associated: Boolean
)

open class MfaException(message: String) : RuntimeException(message)

/** The code given does not match the one expected for the device; every other [MfaException] is not about the code. */
class WrongMfaCodeException(message: String) : MfaException(message)

class MfaDeviceNotFoundException(message: String) : RuntimeException(message)
enum class MfaDeviceRevocationRefusal { LAST_ASSOCIATED_DEVICE, DEFAULT_DEVICE }

class MfaDeviceRevocationException(val refusal: MfaDeviceRevocationRefusal) :
    RuntimeException("Mfa device revocation refused: $refusal")

/** What a revocation is decided on: the device, all the account's devices and its default device. */
data class MfaDeviceRevocationCandidate(
    val device: MfaAccountMethod,
    val accountDevices: List<MfaAccountMethod>,
    val defaultDevice: MfaDeviceId?
)

typealias MfaDeviceRevocationCheck = (MfaDeviceRevocationCandidate) -> Unit

data class MfaDeviceRevoked(val mfaDeviceId: MfaDeviceId, val mfaMethod: MfaMethod)

class UnAssociatedMfaVerificationException(message: String) : RuntimeException(message)
class AssociatedMfaVerificationException(message: String) : RuntimeException(message)

/** Why confirming an enrolled device did not make it associated (see CONTEXT.md, Association Failure). */
enum class MfaAssociationFailureReason { WRONG_CODE, INVALID_TICKET, ALREADY_ASSOCIATED }

class MfaAssociationFailureException(val reason: MfaAssociationFailureReason, message: String) :
    RuntimeException(message)
