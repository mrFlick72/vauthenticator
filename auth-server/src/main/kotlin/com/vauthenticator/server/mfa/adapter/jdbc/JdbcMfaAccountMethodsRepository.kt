package com.vauthenticator.server.mfa.adapter.jdbc

import com.vauthenticator.server.keys.domain.*
import com.vauthenticator.server.mfa.domain.*
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet

@Transactional
class JdbcMfaAccountMethodsRepository(
    private val jdbcClient: JdbcClient,
    private val keyRepository: KeyRepository,
    private val masterKid: MasterKid,
    private val mfaDeviceIdGenerator: () -> MfaDeviceId
) : MfaAccountMethodsRepository {
    override fun findBy(userName: String, mfaMfaMethod: MfaMethod, mfaChannel: String): MfaAccountMethod? =
        jdbcClient.sql("SELECT * FROM MFA_ACCOUNT_METHODS WHERE user_name=:userName AND mfa_method=:mfaMethod AND mfa_channel=:mfaChannel")
            .param("userName", userName)
            .param("mfaMethod", mfaMfaMethod.name)
            .param("mfaChannel", mfaChannel)
            .query { rs, _ -> mfaAccountMethodFrom(rs) }
            .list()
            .firstOrNull()


    override fun findBy(deviceId: MfaDeviceId): MfaAccountMethod? =
        jdbcClient.sql("SELECT * FROM MFA_ACCOUNT_METHODS WHERE mfa_device_id=:mfaDeviceId")
            .param("mfaDeviceId", deviceId.content)
            .query { rs, _ -> mfaAccountMethodFrom(rs) }
            .list()
            .firstOrNull()

    override fun findAll(userName: String): List<MfaAccountMethod> =
        jdbcClient.sql("SELECT * FROM MFA_ACCOUNT_METHODS WHERE user_name=:userName")
            .param("userName", userName)
            .query { rs, _ -> mfaAccountMethodFrom(rs) }
            .list()


    override fun save(
        userName: String,
        mfaMfaMethod: MfaMethod,
        mfaChannel: String,
        associated: Boolean
    ): MfaAccountMethod {
        val existingMethod = findBy(userName, mfaMfaMethod, mfaChannel)
        val kid = existingMethod?.key ?: keyRepository.createKeyFrom(masterKid, KeyType.SYMMETRIC, KeyPurpose.MFA)
        val mfaDeviceId = existingMethod?.mfaDeviceId ?: mfaDeviceIdGenerator.invoke()

        jdbcClient.sql(
            """INSERT INTO MFA_ACCOUNT_METHODS (user_name, mfa_device_id, mfa_method, mfa_channel, key_id, associated) VALUES (:userName, :mfaDeviceId, :mfaMethod, :mfaChannel, :kid, :associated) 
                    ON CONFLICT(user_name, mfa_channel) 
                    DO UPDATE SET mfa_device_id=:mfaDeviceId,
                                mfa_method=:mfaMethod,
                                key_id=:kid,
                                associated=:associated
                                """
        )
            .param("userName", userName)
            .param("mfaDeviceId", mfaDeviceId.content)
            .param("mfaMethod", mfaMfaMethod.name)
            .param("mfaChannel", mfaChannel)
            .param("kid", kid.content())
            .param("associated", associated)
            .update()

        return MfaAccountMethod(userName, mfaDeviceId, kid, mfaMfaMethod, mfaChannel, associated)
    }


    override fun setAsDefault(userName: String, deviceId: MfaDeviceId) {
        getDefaultDevice(userName)?.let {
            jdbcClient.sql("UPDATE MFA_ACCOUNT_METHODS SET default_mfa_method = false WHERE  user_name=:userName AND mfa_device_id=:mfaDeviceId")
                .param("userName", userName)
                .param("mfaDeviceId", it.content)
                .update()
        }

        jdbcClient.sql("UPDATE MFA_ACCOUNT_METHODS SET default_mfa_method = true WHERE  user_name=:userName AND mfa_device_id=:mfaDeviceId")
            .param("userName", userName)
            .param("mfaDeviceId", deviceId.content)
            .update()
    }

    override fun getDefaultDevice(userName: String): MfaDeviceId? =
        jdbcClient.sql("SELECT mfa_device_id FROM MFA_ACCOUNT_METHODS WHERE user_name=:userName AND default_mfa_method=true")
            .param("userName", userName)
            .query { rs, _ -> MfaDeviceId(rs.getString("mfa_device_id")) }
            .list()
            .firstOrNull()

    private fun mfaAccountMethodFrom(rs: ResultSet) = MfaAccountMethod(
        userName = rs.getString("user_name"),
        mfaDeviceId = MfaDeviceId(rs.getString("mfa_device_id")),
        key = Kid(rs.getString("key_id")),
        mfaMethod = MfaMethod.valueOf(rs.getString("mfa_method")),
        mfaChannel = rs.getString("mfa_channel"),
        associated = rs.getBoolean("associated"),
    )

    override fun revoke(userName: String, mfaDeviceId: MfaDeviceId, check: MfaDeviceRevocationCheck): MfaAccountMethod {
        val accountDevices = jdbcClient.sql("SELECT * FROM MFA_ACCOUNT_METHODS WHERE user_name=:userName FOR UPDATE")
            .param("userName", userName)
            .query { rs, _ -> mfaAccountMethodFrom(rs) }
            .list()
        val device = accountDevices.find { it.mfaDeviceId == mfaDeviceId }
            ?: throw MfaDeviceNotFoundException("mfa device not found")

        check(MfaDeviceRevocationCandidate(device, accountDevices, getDefaultDevice(userName)))

        jdbcClient.sql("DELETE FROM MFA_ACCOUNT_METHODS WHERE user_name=:userName AND mfa_device_id=:mfaDeviceId")
            .param("userName", userName)
            .param("mfaDeviceId", mfaDeviceId.content)
            .update()
        return device
    }
}
