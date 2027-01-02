package com.vauthenticator.server.mfa

import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.keys.domain.KeyDecrypter
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.MasterKid
import com.vauthenticator.server.mfa.adapter.jdbc.JdbcMfaAccountMethodsRepository
import com.vauthenticator.server.mfa.adapter.totp.TaimosOtpMfa
import com.vauthenticator.server.mfa.domain.*
import com.vauthenticator.server.mfa.domain.SensitiveDataMaskerResolver
import com.vauthenticator.server.mfa.domain.SensitiveEmailMasker
import com.vauthenticator.server.mfa.domain.SensitivePhoneMasker
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketRepository
import java.time.Clock
import java.time.Duration
import java.util.*
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient

@Configuration(proxyBeanMethods = false)
class MfaConfig {

    @Bean("mfaAccountMethodsRepository")
    fun jdbcMfaAccountMethodsRepository(
        keyRepository: KeyRepository,
        jdbcClient: JdbcClient,
        @Value("\${key.master-key.id}") masterKey: String
    ): MfaAccountMethodsRepository =
        JdbcMfaAccountMethodsRepository(
            jdbcClient,
            keyRepository,
            MasterKid(masterKey)
        ) { MfaDeviceId(UUID.randomUUID().toString()) }

    @Bean
    fun sensitiveEmailMasker() = SensitiveEmailMasker()

    @Bean
    fun sensitivePhoneMasker() = SensitivePhoneMasker()

    @Bean
    fun sensitiveDataMaskerResolver(
        sensitiveEmailMasker: SensitiveEmailMasker,
        sensitivePhoneMasker: SensitivePhoneMasker
    ) = SensitiveDataMaskerResolver(
        mapOf(
            MfaMethod.EMAIL_MFA_METHOD to sensitiveEmailMasker,
            MfaMethod.SMS_MFA_METHOD to sensitivePhoneMasker
        )
    )

    @Bean
    fun mfaMethodsEnrolmentAssociation(
        ticketRepository: TicketRepository,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        mfaVerifier: MfaVerifier
    ) =
        MfaMethodsEnrollmentAssociation(ticketRepository, mfaAccountMethodsRepository, mfaVerifier)

    @Bean
    fun mfaDevices(
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        keyRepository: KeyRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>
    ) = MfaDevices(mfaAccountMethodsRepository, keyRepository, eventsDispatcher)

    @Bean
    fun mfaMethodsEnrollment(
        issueMfaChallenge: IssueMfaChallenge,
        ticketCreator: TicketCreator,
        ticketRepository: TicketRepository,
        accountRepository: AccountRepository,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        sensitiveDataMaskerResolver: SensitiveDataMaskerResolver
    ) = MfaMethodsEnrollment(
        accountRepository,
        ticketCreator,
        ticketRepository,
        issueMfaChallenge,
        mfaAccountMethodsRepository,
        sensitiveDataMaskerResolver
    )

    @Bean
    fun otpMfa(
        keyRepository: KeyRepository,
        keyDecrypter: KeyDecrypter,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        otpConfigurationProperties: OtpConfigurationProperties
    ) = TaimosOtpMfa(
        keyDecrypter,
        keyRepository,
        mfaAccountMethodsRepository,
        otpConfigurationProperties.length,
        otpConfigurationProperties.timeToLiveInSeconds
    )

    @Bean
    fun issueMfaChallenge(
        accountRepository: AccountRepository,
        otpMfa: OtpMfa,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        clock: Clock,
        otpConfigurationProperties: OtpConfigurationProperties
    ) = IssueMfaChallenge(
        accountRepository, otpMfa, eventsDispatcher, mfaAccountMethodsRepository, clock,
        // a code is valid only for its time to live
        Duration.ofSeconds(otpConfigurationProperties.timeToLiveInSeconds.toLong())
    )

    @Bean
    fun otpMfaVerifier(
        otpMfa: OtpMfa,
        accountRepository: AccountRepository,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    ) = OtpMfaVerifier(accountRepository, otpMfa, mfaAccountMethodsRepository)
}

@ConfigurationProperties("mfa.otp")
data class OtpConfigurationProperties(val length: Int, val timeToLiveInSeconds: Int)