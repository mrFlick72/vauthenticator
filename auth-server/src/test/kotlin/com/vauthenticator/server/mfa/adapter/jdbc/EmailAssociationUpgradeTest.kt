package com.vauthenticator.server.mfa.adapter.jdbc

import org.junit.jupiter.api.AfterEach
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.Kid
import com.vauthenticator.server.keys.domain.MasterKid
import com.vauthenticator.server.mfa.domain.AssociateVerifiedEmail
import com.vauthenticator.server.mfa.domain.MfaDeviceId
import com.vauthenticator.server.mfa.domain.MfaMethod.EMAIL_MFA_METHOD
import com.vauthenticator.server.mfa.domain.MfaMethod.SMS_MFA_METHOD
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.JdbcUtils
import com.vauthenticator.server.support.JdbcUtils.jdbcClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Files
import java.nio.file.Paths
import java.util.UUID

private const val PHONE = "+39 339 2323223"
private const val MOVED_TO_SMS = "moved-to-sms@domain.com"
private const val WITH_EMAIL_DEVICE = "with-email-device@domain.com"
private const val ONLY_ENROLLED = "only-enrolled@domain.com"
private const val NOT_VERIFIED = "not-verified@domain.com"

/** Runs the statements of the 0.11 upgrade notes as they are written there, on the tables of a 0.10 database. */
class EmailAssociationUpgradeTest {

    private val keyRepository = mockk<KeyRepository> {
        every { createKeyFrom(any(), any(), any()) } returns Kid("A_KID")
    }
    private val devices = JdbcMfaAccountMethodsRepository(jdbcClient, keyRepository, MasterKid("A_MASTER_KEY")) {
        MfaDeviceId(UUID.randomUUID().toString())
    }
    private val associateVerifiedEmail = AssociateVerifiedEmail(
        JdbcEmailAssociationRepository(
            jdbcClient,
            TransactionTemplate(DataSourceTransactionManager(JdbcUtils.dataSource))
        ),
        devices
    )

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        jdbcClient.sql("DROP TABLE MFA_EMAIL_ASSOCIATION").update()
        dropAccounts()
        jdbcClient.sql(
            """
            CREATE TABLE ACCOUNT
            (
                username       varchar(255) not null primary key,
                password       varchar(255) not null,
                email          varchar(255) not null unique,
                email_verified boolean      not null default false
            )
            """
        ).update()

        listOf(MOVED_TO_SMS, WITH_EMAIL_DEVICE, ONLY_ENROLLED).forEach { account(it, emailVerified = true) }
        account(NOT_VERIFIED, emailVerified = false)

        // verified by link, then the phone made default and the email revoked
        val email = devices.save(MOVED_TO_SMS, EMAIL_MFA_METHOD, MOVED_TO_SMS, true)
        val phone = devices.save(MOVED_TO_SMS, SMS_MFA_METHOD, PHONE, true)
        devices.setAsDefault(MOVED_TO_SMS, phone.mfaDeviceId)
        devices.revoke(MOVED_TO_SMS, email.mfaDeviceId) {}

        devices.setAsDefault(
            WITH_EMAIL_DEVICE,
            devices.save(WITH_EMAIL_DEVICE, EMAIL_MFA_METHOD, WITH_EMAIL_DEVICE, true).mfaDeviceId
        )
        devices.save(ONLY_ENROLLED, EMAIL_MFA_METHOD, ONLY_ENROLLED, false)
        // enabled by an administrator before its email was verified
        devices.setAsDefault(NOT_VERIFIED, devices.save(NOT_VERIFIED, SMS_MFA_METHOD, PHONE, true).mfaDeviceId)

        jdbcClient.sql(upgradeStatements()).update()
    }

    @AfterEach
    fun dropAccounts() {
        jdbcClient.sql("DROP TABLE IF EXISTS ACCOUNT CASCADE").update()
    }

    @Test
    fun `an email device revoked before the upgrade does not come back`() {
        associate(MOVED_TO_SMS)

        assertThat(devices.findAll(MOVED_TO_SMS).map { it.mfaChannel }).containsExactly(PHONE)
    }

    @Test
    fun `an email associated before the upgrade keeps its device, and a later revocation`() {
        val before = devices.findAll(WITH_EMAIL_DEVICE)

        associate(WITH_EMAIL_DEVICE)
        assertThat(devices.findAll(WITH_EMAIL_DEVICE)).isEqualTo(before)

        devices.save(WITH_EMAIL_DEVICE, SMS_MFA_METHOD, PHONE, true)
        devices.revoke(WITH_EMAIL_DEVICE, before.single().mfaDeviceId) {}
        associate(WITH_EMAIL_DEVICE)
        assertThat(devices.findAll(WITH_EMAIL_DEVICE).map { it.mfaChannel }).containsExactly(PHONE)
    }

    @Test
    fun `an email never associated is associated after the upgrade`() {
        associate(ONLY_ENROLLED)

        assertThat(devices.findAll(ONLY_ENROLLED).single().associated).isTrue()
    }

    @Test
    fun `an email verified only after the upgrade is associated, and the default device stays`() {
        associate(NOT_VERIFIED)

        assertThat(devices.findAll(NOT_VERIFIED).filter { it.associated }.map { it.mfaChannel })
            .containsExactlyInAnyOrder(PHONE, NOT_VERIFIED)
        val phone = devices.findAll(NOT_VERIFIED).single { it.mfaChannel == PHONE }
        assertThat(devices.getDefaultDevice(NOT_VERIFIED)).isEqualTo(phone.mfaDeviceId)
    }

    @Test
    fun `the upgrade makes the table of a new installation`() {
        val upgraded = columns()

        JdbcUtils.resetDb()

        assertThat(upgraded).isNotEmpty().isEqualTo(columns())
    }

    private fun account(email: String, emailVerified: Boolean) {
        jdbcClient.sql(
            "INSERT INTO ACCOUNT (username, password, email, email_verified) VALUES (:email, 'a-hash', :email, :emailVerified)"
        )
            .param("email", email)
            .param("emailVerified", emailVerified)
            .update()
    }

    private fun associate(email: String) = associateVerifiedEmail.execute(
        anAccountHolder().copy(username = email, email = email, emailVerified = true)
    )

    private fun upgradeStatements() =
        Regex("```sql\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
            .findAll(Files.readString(Paths.get("../changelog/0.11.md")))
            .map { it.groupValues[1] }
            .single { it.contains("MFA_EMAIL_ASSOCIATION") }

    private fun columns() = jdbcClient.sql(
        """
        SELECT c.column_name, c.data_type, c.character_maximum_length, c.is_nullable, k.ordinal_position AS key_position
        FROM information_schema.columns c
        LEFT JOIN information_schema.key_column_usage k USING (table_schema, table_name, column_name)
        WHERE c.table_name = 'mfa_email_association'
        ORDER BY c.ordinal_position
        """
    ).query().listOfRows()
}
