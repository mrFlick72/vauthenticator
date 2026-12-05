package com.vauthenticator.server.mfa

import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.communication.communicationRequestIds
import com.vauthenticator.server.communication.domain.*
import com.vauthenticator.server.communication.domain.CommunicationRequestEMailSender
import com.vauthenticator.server.communication.domain.CommunicationRequestSender
import com.vauthenticator.server.communication.domain.CommunicationRequestSmsSender
import com.vauthenticator.server.keys.domain.KeyDecrypter
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.MasterKid
import com.vauthenticator.server.mask.SensitiveDataMaskerResolver
import com.vauthenticator.server.mask.SensitiveEmailMasker
import com.vauthenticator.server.mask.SensitivePhoneMasker
import com.vauthenticator.server.mfa.adapter.jdbc.JdbcMfaAccountMethodsRepository
import com.vauthenticator.server.mfa.domain.*
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketRepository
import java.time.Clock
import java.time.Duration
import java.util.*
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate

@Configuration(proxyBeanMethods = false)
class MfaConfig {

    @Bean("mfaAccountMethodsRepository")
    fun jdbcMfaAccountMethodsRepository(
        keyRepository: KeyRepository,
        jdbcTemplate: JdbcTemplate,
        @Value("\${key.master-key.id}") masterKey: String
    ): MfaAccountMethodsRepository =
        JdbcMfaAccountMethodsRepository(
            jdbcTemplate,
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
        mfaSender: MfaChallengeSender,
        ticketCreator: TicketCreator,
        ticketRepository: TicketRepository,
        accountRepository: AccountRepository,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        sensitiveDataMaskerResolver: SensitiveDataMaskerResolver
    ) = MfaMethodsEnrollment(
        accountRepository,
        ticketCreator,
        ticketRepository,
        mfaSender,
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
        otpConfigurationProperties
    )

    @Bean
    fun otpMfaSender(
        accountRepository: AccountRepository,
        otpMfa: OtpMfa,
        mfaMailSender: EMailSenderService,
        smsSenderService: SmsSenderService,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository
    ) = MfaChallengeSender(accountRepository, otpMfa, mfaMailSender, smsSenderService, mfaAccountMethodsRepository)

    @Bean
    fun otpMfaVerifier(
        otpMfa: OtpMfa,
        accountRepository: AccountRepository,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    ) = OtpMfaVerifier(accountRepository, otpMfa, mfaAccountMethodsRepository)

    // an MFA code is worth sending only while it is valid
    @Bean
    fun mfaSmsSender(
        communicationRequestSender: CommunicationRequestSender,
        clock: Clock,
        otpConfigurationProperties: OtpConfigurationProperties
    ): SmsSenderService = CommunicationRequestSmsSender(
        SmsType.MFA, communicationRequestSender, clock, communicationRequestIds,
        Duration.ofSeconds(otpConfigurationProperties.timeToLiveInSeconds.toLong())
    )

    @Bean
    fun mfaMailSender(
        communicationRequestSender: CommunicationRequestSender,
        clock: Clock,
        otpConfigurationProperties: OtpConfigurationProperties
    ): EMailSenderService = CommunicationRequestEMailSender(
        EMailType.MFA, communicationRequestSender, clock, communicationRequestIds,
        Duration.ofSeconds(otpConfigurationProperties.timeToLiveInSeconds.toLong())
    )
}

@ConfigurationProperties("mfa.otp")
data class OtpConfigurationProperties(val length: Int, val timeToLiveInSeconds: Int)