package com.vauthenticator.server.keys.adapter.spring

import com.nimbusds.jose.jwk.JWK
import com.nimbusds.jose.jwk.JWKSelector
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.proc.SecurityContext
import com.vauthenticator.server.keys.domain.KeyDecrypter
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.KeyType
import com.vauthenticator.server.keys.domain.Keys
import com.vauthenticator.server.keys.domain.Kid
import java.security.KeyPair
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey

class KeysJWKSource(
    private val keyDecrypter: KeyDecrypter,
    private val keyRepository: KeyRepository
) : JWKSource<SecurityContext?> {
    override fun get(jwkSelector: JWKSelector, context: SecurityContext?): MutableList<JWK> {
        val rsaKey: List<RSAKey> = keyRepository.signatureKeys().generateRsas(keyDecrypter)
        val jwkSet = JWKSet(rsaKey)
        return jwkSelector.select(jwkSet)
    }
}

private fun Keys.generateRsas(keyDecrypter: KeyDecrypter) = this.keys
    .filter { it.type == KeyType.ASYMMETRIC }
    .map { mapOf("kid" to it.kid, "keyPair" to it.dataKey.keyPairWith(keyDecrypter)) }
    .map {
        val keyPair = it["keyPair"] as KeyPair
        val kid = it["kid"] as Kid
        RSAKey.Builder(keyPair.public as RSAPublicKey)
            .privateKey(keyPair.private as RSAPrivateKey)
            .keyID(kid.content())
            .build()
    }
