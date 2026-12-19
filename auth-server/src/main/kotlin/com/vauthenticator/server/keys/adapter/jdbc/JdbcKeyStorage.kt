package com.vauthenticator.server.keys.adapter.jdbc

import com.vauthenticator.platform.extensions.expirationTimeStampInSecondFromNow
import com.vauthenticator.server.keys.domain.*
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import java.sql.ResultSet
import java.time.Clock
import java.time.Duration

class JdbcKeyStorage(
    private val jdbcClient: JdbcClient,
    private val clock: Clock,
    ) : KeyStorage {

    private val logger = LoggerFactory.getLogger(JdbcKeyStorage::class.java)

    override fun store(
        masterKid: MasterKid,
        kid: Kid,
        dataKey: DataKey,
        keyType: KeyType,
        keyPurpose: KeyPurpose
    ) {
        jdbcClient.sql(
            """
                INSERT INTO KEYS(
                    key_id,
                    master_key_id,
                    key_purpose,
                    key_type,
                    encrypted_private_key,
                    public_key,
                    enabled,
                    key_expiration_date_timestamp
                ) VALUES (:kid, :masterKid, :keyPurpose, :keyType, :encryptedPrivateKey, :publicKey, :enabled, :expirationDateTimestamp)
                """.trimIndent()
        )
            .param("kid", kid.content())
            .param("masterKid", masterKid.content())
            .param("keyPurpose", keyPurpose.name)
            .param("keyType", keyType.name)
            .param("encryptedPrivateKey", dataKey.encryptedPrivateKeyAsString())
            .param("publicKey", dataKey.publicKeyAsString())
            .param("enabled", true)
            .param("expirationDateTimestamp", Duration.ofSeconds(0).toSeconds())
            .update()
    }

    override fun signatureKeys(): Keys = Keys(
        jdbcClient.sql("SELECT * FROM KEYS WHERE key_purpose = :keyPurpose;")
            .param("keyPurpose", KeyPurpose.SIGNATURE.name)
            .query { rs, _ -> keyFrom(rs) }
            .list()
    )


    override fun findOne(kid: Kid, keyPurpose: KeyPurpose): Key {
        return jdbcClient.sql("SELECT * FROM KEYS WHERE key_id = :kid AND key_purpose = :keyPurpose;")
            .param("kid", kid.content())
            .param("keyPurpose", keyPurpose.name)
            .query { rs, _ -> keyFrom(rs) }
            .list()
            .first()
    }

    private fun keyFrom(rs: ResultSet) = Key(
        kid = Kid(rs.getString("key_id")),
        masterKid = MasterKid(rs.getString("master_key_id")),
        keyPurpose = KeyPurpose.valueOf(rs.getString("key_purpose")),
        enabled = rs.getBoolean("enabled"),
        type = KeyType.valueOf(rs.getString("key_type")),
        expirationDateTimestamp = rs.getLong("key_expiration_date_timestamp"),
        dataKey = DataKey.from(
            rs.getString("encrypted_private_key"),
            rs.getString("public_key"),
        )
    )

    override fun justDeleteKey(kid: Kid, keyPurpose: KeyPurpose) {
        jdbcClient.sql("DELETE FROM KEYS WHERE  key_id = :kid AND key_purpose = :keyPurpose;")
            .param("kid", kid.content())
            .param("keyPurpose", keyPurpose.name)
            .update()
    }

    override fun keyDeleteJodPlannedFor(kid: Kid, ttl: Duration, keyPurpose: KeyPurpose) {
        jdbcClient.sql("UPDATE KEYS SET key_expiration_date_timestamp=:expirationDateTimestamp, enabled=:enabled WHERE key_id =:kid AND key_expiration_date_timestamp=0 AND key_purpose=:keyPurpose")
            .param("expirationDateTimestamp", ttl.expirationTimeStampInSecondFromNow(clock))
            .param("enabled", false)
            .param("kid", kid.content())
            .param("keyPurpose", keyPurpose.name)
            .update()
    }

}
