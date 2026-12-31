package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.keys.domain.KeyPurpose
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.KeyType
import com.vauthenticator.server.keys.domain.Kid
import com.vauthenticator.server.keys.domain.MasterKid
import com.vauthenticator.server.mask.SensitiveDataMaskerResolver
import com.vauthenticator.server.mask.SensitiveEmailMasker
import com.vauthenticator.server.mfa.adapter.jdbc.JdbcEmailAssociationRepository
import com.vauthenticator.server.mfa.adapter.jdbc.JdbcMfaAccountMethodsRepository
import com.vauthenticator.server.mfa.domain.MfaMethod.EMAIL_MFA_METHOD
import com.vauthenticator.server.mfa.domain.MfaMethod.SMS_MFA_METHOD
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.ClientAppFixture.aClientAppId
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JdbcUtils
import com.vauthenticator.server.support.RecordingEventsDispatcher
import com.vauthenticator.server.ticket.domain.TicketId
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit.SECONDS

private const val PHONE = "+39 339 2323223"

/** On the real tables, since "once" is what the database makes of two transactions. */
class AssociateVerifiedEmailTest {

    private val account = anAccountHolder().copy(emailVerified = true)
    private val keyRepository = mockk<KeyRepository>()
    private val devices = JdbcMfaAccountMethodsRepository(JdbcUtils.jdbcClient, keyRepository, MasterKid("A_MASTER_KEY")) {
        MfaDeviceId(UUID.randomUUID().toString())
    }
    private val uut = AssociateVerifiedEmail(
        JdbcEmailAssociationRepository(
            JdbcUtils.jdbcClient,
            TransactionTemplate(DataSourceTransactionManager(JdbcUtils.dataSource))
        ),
        devices
    )

    @BeforeEach
    fun setUp() {
        JdbcUtils.resetDb()
        every { keyRepository.createKeyFrom(any(), KeyType.SYMMETRIC, KeyPurpose.MFA) } returns Kid("A_KID")
    }

    @Test
    fun `a verified email becomes an associated default device`() {
        uut.execute(account)

        val device = devices.findAll(EMAIL).single()
        assertThat(device.mfaMethod).isEqualTo(EMAIL_MFA_METHOD)
        assertThat(device.mfaChannel).isEqualTo(EMAIL)
        assertThat(device.associated).isTrue()
        assertThat(devices.getDefaultDevice(EMAIL)).isEqualTo(device.mfaDeviceId)
    }

    @Test
    fun `an email not verified is left alone`() {
        uut.execute(account.copy(emailVerified = false))
        assertThat(devices.findAll(EMAIL)).isEmpty()

        uut.execute(account)
        assertThat(devices.findAll(EMAIL)).hasSize(1)
    }

    @Test
    fun `a default device already chosen stays the default`() {
        val phone = devices.save(EMAIL, SMS_MFA_METHOD, PHONE, true)
        devices.setAsDefault(EMAIL, phone.mfaDeviceId)

        uut.execute(account)

        assertThat(associatedChannels()).containsExactlyInAnyOrder(PHONE, EMAIL)
        assertThat(devices.getDefaultDevice(EMAIL)).isEqualTo(phone.mfaDeviceId)
    }

    @Test
    fun `an email only enrolled becomes associated as the same device`() {
        val enrolled = devices.save(EMAIL, EMAIL_MFA_METHOD, EMAIL, false)

        uut.execute(account)

        assertThat(devices.findAll(EMAIL)).containsExactly(enrolled.copy(associated = true))
        assertThat(devices.getDefaultDevice(EMAIL)).isEqualTo(enrolled.mfaDeviceId)
    }

    @Test
    fun `an email already associated makes no second device, and once revoked does not come back`() {
        val associated = devices.save(EMAIL, EMAIL_MFA_METHOD, EMAIL, true)
        devices.setAsDefault(EMAIL, associated.mfaDeviceId)

        uut.execute(account)
        assertThat(devices.findAll(EMAIL)).containsExactly(associated)

        revokeTheEmailDevice()
        uut.execute(account)
        assertThat(associatedChannels()).containsExactly(PHONE)
    }

    @Test
    fun `a revoked email device does not come back`() {
        uut.execute(account)

        revokeTheEmailDevice()
        uut.execute(account)

        assertThat(associatedChannels()).containsExactly(PHONE)
    }

    @Test
    fun `an email changed later is associated too, and the default device stays`() {
        uut.execute(account)
        val firstDevice = devices.getDefaultDevice(EMAIL)

        uut.execute(account.copy(email = "new@domain.com"))

        assertThat(associatedChannels()).containsExactlyInAnyOrder(EMAIL, "new@domain.com")
        assertThat(devices.getDefaultDevice(EMAIL)).isEqualTo(firstDevice)
    }

    @Test
    fun `enrolling an SMS device first still leaves the email associated`() {
        val enrollment = MfaMethodsEnrollment(
            mockk<AccountHolders> { every { find(EMAIL) } returns account },
            mockk { every { createTicketFor(any(), any(), any()) } returns TicketId("A_TICKET") },
            mockk(relaxed = true),
            mockk(relaxed = true),
            devices,
            SensitiveDataMaskerResolver(mapOf(EMAIL_MFA_METHOD to SensitiveEmailMasker())),
            uut
        )

        enrollment.enroll(EMAIL, SMS_MFA_METHOD, PHONE, aClientAppId())

        val listed = enrollment.getEnrollmentsFor(EMAIL).single()
        assertThat(listed.mfaChannel).isEqualTo(EMAIL)
        assertThat(listed.default).isTrue()
    }

    @Test
    fun `a revocation asked before the email is associated is decided as if it were`() {
        val phone = devices.save(EMAIL, SMS_MFA_METHOD, PHONE, true)
        devices.setAsDefault(EMAIL, phone.mfaDeviceId)
        val mfaDevices = MfaDevices(
            devices,
            mockk(relaxed = true),
            RecordingEventsDispatcher(),
            mockk<AccountHolders> { every { find(EMAIL) } returns account },
            uut
        )

        val refused = assertThrows(MfaDeviceRevocationException::class.java) {
            mfaDevices.revoke(EMAIL, phone.mfaDeviceId, aClientAppId())
        }
        assertThat(refused.refusal).isEqualTo(MfaDeviceRevocationRefusal.DEFAULT_DEVICE)

        mfaDevices.setAsDefault(EMAIL, devices.findBy(EMAIL, EMAIL_MFA_METHOD, EMAIL)!!.mfaDeviceId)
        mfaDevices.revoke(EMAIL, phone.mfaDeviceId, aClientAppId())
        assertThat(associatedChannels()).containsExactly(EMAIL)
    }

    @Test
    fun `two requests at once make one device`() {
        val firstIsAssociating = CountDownLatch(1)
        every { keyRepository.createKeyFrom(any(), any(), any()) } answers {
            firstIsAssociating.countDown()
            Thread.sleep(500)
            Kid("A_KID")
        }

        val first = CompletableFuture.runAsync { uut.execute(account) }
        assertThat(firstIsAssociating.await(5, SECONDS)).isTrue()
        uut.execute(account)

        // read before the first is waited for: the second request goes on only once there is a device
        assertThat(associatedChannels()).containsExactly(EMAIL)
        first.get(5, SECONDS)
        assertThat(devices.findAll(EMAIL)).hasSize(1)
        verify(exactly = 1) { keyRepository.createKeyFrom(any(), any(), any()) }
    }

    @Test
    fun `a request that waited for one that failed associates the email itself`() {
        val firstIsAssociating = CountDownLatch(1)
        every { keyRepository.createKeyFrom(any(), any(), any()) } answers {
            firstIsAssociating.countDown()
            Thread.sleep(500)
            throw IllegalStateException("no key")
        } andThen Kid("A_KID")

        val first = CompletableFuture.runAsync { uut.execute(account) }
        assertThat(firstIsAssociating.await(5, SECONDS)).isTrue()
        uut.execute(account)

        assertThrows(ExecutionException::class.java) { first.get(5, SECONDS) }
        assertThat(associatedChannels()).containsExactly(EMAIL)
    }

    @Test
    fun `an association that fails leaves nothing behind, and the next request tries again`() {
        // a checked exception: what a transaction annotation would commit
        every { keyRepository.createKeyFrom(any(), any(), any()) } throws Exception("no key") andThen Kid("A_KID")

        assertThrows(Exception::class.java) { uut.execute(account) }
        assertThat(rows()).isZero()

        uut.execute(account)
        assertThat(rows()).isOne()
        assertThat(associatedChannels()).containsExactly(EMAIL)
    }

    private fun revokeTheEmailDevice() {
        val phone = devices.save(EMAIL, SMS_MFA_METHOD, PHONE, true)
        devices.setAsDefault(EMAIL, phone.mfaDeviceId)
        devices.revoke(EMAIL, devices.findBy(EMAIL, EMAIL_MFA_METHOD, EMAIL)!!.mfaDeviceId) {}
    }

    private fun associatedChannels() = devices.findAll(EMAIL).filter { it.associated }.map { it.mfaChannel }

    private fun rows() =
        JdbcUtils.jdbcClient.sql("SELECT count(*) FROM MFA_EMAIL_ASSOCIATION").query(Int::class.java).single()
}
