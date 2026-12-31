package com.vauthenticator.server.account.adapter.restclient

import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.JWKMatcher
import com.nimbusds.jose.jwk.JWKSelector
import com.nimbusds.jwt.SignedJWT
import com.vauthenticator.platform.extensions.encoder
import com.vauthenticator.server.keys.adapter.java.JavaSecurityCryptographicOperations
import com.vauthenticator.server.keys.adapter.java.JavaSecurityKeyDecrypter
import com.vauthenticator.server.keys.adapter.java.JavaSecurityKeyGenerator
import com.vauthenticator.server.keys.adapter.java.KeyGeneratorMasterKeyRepository
import com.vauthenticator.server.keys.adapter.java.KeyGeneratorMasterKeyStorage
import com.vauthenticator.server.keys.adapter.jdbc.JdbcKeyStorage
import com.vauthenticator.server.keys.adapter.kms.KmsKeyDecrypter
import com.vauthenticator.server.keys.adapter.kms.KmsKeyGenerator
import com.vauthenticator.server.keys.adapter.spring.KeysJWKSource
import com.vauthenticator.server.keys.domain.*
import com.vauthenticator.server.support.JdbcUtils
import com.vauthenticator.server.support.KeysUtils.aNewMasterKey
import com.vauthenticator.server.support.KeysUtils.kmsClient
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.*
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors

private const val ISSUER = "https://auth.example.com"
private val NOW = Instant.parse("2026-12-31T10:00:00.750Z")

class InternalTokenFactoryTest {

    private val clock = MovingClock(NOW)
    private val javaMasterKey = MasterKid("a-master-key")

    private lateinit var keyRepository: KeyRepository
    private lateinit var jwkSource: KeysJWKSource
    private lateinit var uut: InternalTokenFactory

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        val operations = JavaSecurityCryptographicOperations(
            KeyGeneratorMasterKeyRepository(
                KeyGeneratorMasterKeyStorage(
                    mapOf(javaMasterKey.content() to encoder.encode(ByteArray(32) { it.toByte() }).decodeToString())
                )
            )
        )
        signingWith(JavaSecurityKeyGenerator(operations), JavaSecurityKeyDecrypter(javaMasterKey.content(), operations))
    }

    private fun signingWith(keyGenerator: KeyGenerator, keyDecrypter: KeyDecrypter) {
        keyRepository =
            KeyRepository({ UUID.randomUUID().toString() }, JdbcKeyStorage(JdbcUtils.jdbcClient, clock), keyGenerator)
        jwkSource = KeysJWKSource(keyDecrypter, keyRepository)
        uut = InternalTokenFactory(keyRepository, NimbusJwtEncoder { selector, context -> jwkSource.get(selector, context) }, ISSUER, clock)
    }

    @Test
    fun `it carries the claims of the internal token and no other, signed with a current key`() {
        val kid = keyRepository.createKeyFrom(javaMasterKey)

        assertIsTheInternalTokenSignedWith(kid)
    }

    @Test
    fun `it is signed with a KMS key too`() {
        signingWith(KmsKeyGenerator(kmsClient), KmsKeyDecrypter(kmsClient))
        val kid = keyRepository.createKeyFrom(aNewMasterKey())

        assertIsTheInternalTokenSignedWith(kid)
    }

    private fun assertIsTheInternalTokenSignedWith(kid: Kid) {
        val token = SignedJWT.parse(uut.token())

        assertThat(token.header.toJSONObject()).isEqualTo(mapOf("alg" to "RS256", "kid" to kid.content()))
        val claims = token.jwtClaimsSet
        assertThat(claims.claims.keys).containsExactlyInAnyOrder("iss", "aud", "scope", "iat", "exp", "jti")
        assertThat(claims.issuer).isEqualTo(ISSUER)
        assertThat(claims.audience).containsExactly("vauthenticator-identity-server")
        assertThat(claims.getClaim("scope")).isEqualTo(listOf("internal:identity"))
        assertThat(claims.issueTime.toInstant()).isEqualTo("2026-12-31T10:00:00Z")
        assertThat(claims.expirationTime.toInstant()).isEqualTo("2026-12-31T10:01:00Z")
        assertThat(claims.jwtid).isNotBlank()

        val published = jwkSource.get(JWKSelector(JWKMatcher.Builder().keyID(kid.content()).build()), null).single()
        assertThat(token.verify(RSASSAVerifier(published.toRSAKey().toRSAPublicKey()))).isTrue()
    }

    @Test
    fun `it is reused until 10 seconds before it expires`() {
        keyRepository.createKeyFrom(javaMasterKey)
        val token = uut.token()

        clock.now = Instant.parse("2026-12-31T10:00:49.999Z")
        assertThat(uut.token()).isEqualTo(token)

        clock.now = Instant.parse("2026-12-31T10:00:50Z")
        val next = uut.token()
        assertThat(claimsOf(next).jwtid).isNotEqualTo(claimsOf(token).jwtid)
        assertThat(claimsOf(next).expirationTime.toInstant()).isEqualTo("2026-12-31T10:01:50Z")
    }

    @Test
    fun `a rotated key is not used for a new token`() {
        val rotated = keyRepository.createKeyFrom(javaMasterKey)
        assertThat(kidOf(uut.token())).isEqualTo(rotated.content())

        // the rotated key still verifies the tokens already signed, so it is still published
        val current = SignatureKeyRotation(keyRepository).rotate(javaMasterKey, rotated, Duration.ofHours(1))
        assertThat(keyRepository.signatureKeys().keys).hasSize(2)

        // the token in use is replaced at once, and so are the next ones
        assertThat(kidOf(uut.token())).isEqualTo(current.content())
        repeat(10) {
            clock.now += Duration.ofMinutes(1)
            assertThat(kidOf(uut.token())).isEqualTo(current.content())
        }
    }

    @Test
    fun `a deleted key is not used for a new token`() {
        val deleted = keyRepository.createKeyFrom(javaMasterKey)
        val token = uut.token()
        val current = keyRepository.createKeyFrom(javaMasterKey)
        assertThat(uut.token()).isEqualTo(token)

        keyRepository.deleteKeyFor(deleted, KeyPurpose.SIGNATURE)

        assertThat(kidOf(uut.token())).isEqualTo(current.content())
    }

    @Test
    fun `without a signature key there is no token`() {
        assertThatThrownBy { uut.token() }.isInstanceOf(KeyNotFoundException::class.java)
    }

    @Test
    fun `callers at the same time share one token`() {
        keyRepository.createKeyFrom(javaMasterKey)
        val callers = 8
        val together = CyclicBarrier(callers)

        val tokens = Executors.newFixedThreadPool(callers).use { pool ->
            pool.invokeAll(List(callers) { Callable { together.await(); uut.token() } }).map { it.get() }
        }

        assertThat(tokens.toSet()).hasSize(1)
    }

    private fun kidOf(token: String) = SignedJWT.parse(token).header.keyID

    private fun claimsOf(token: String) = SignedJWT.parse(token).jwtClaimsSet

    private class MovingClock(@Volatile var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }
}
