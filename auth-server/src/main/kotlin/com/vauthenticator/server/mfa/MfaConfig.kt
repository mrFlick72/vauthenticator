package com.vauthenticator.server.mfa

import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.keys.domain.KeyDecrypter
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.MasterKid
import com.vauthenticator.server.mask.SensitiveDataMaskerResolver
import com.vauthenticator.server.mask.SensitiveEmailMasker
import com.vauthenticator.server.mask.SensitivePhoneMasker
import com.vauthenticator.server.mfa.adapter.jdbc.JdbcEmailAssociationRepository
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
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionOperations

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
    fun associateVerifiedEmail(
        jdbcClient: JdbcClient,
        transactions: TransactionOperations,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository
    ) = AssociateVerifiedEmail(
        JdbcEmailAssociationRepository(jdbcClient, transactions),
        mfaAccountMethodsRepository
    )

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
        mfaVerifier: MfaVerifier,
        accountHolders: AccountHolders,
        associateVerifiedEmail: AssociateVerifiedEmail
    ) = MfaMethodsEnrollmentAssociation(
        ticketRepository,
        mfaAccountMethodsRepository,
        mfaVerifier,
        accountHolders,
        associateVerifiedEmail
    )

    @Bean
    fun mfaDevices(
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        keyRepository: KeyRepository,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        accountHolders: AccountHolders,
        associateVerifiedEmail: AssociateVerifiedEmail
    ) = MfaDevices(
        mfaAccountMethodsRepository,
        keyRepository,
        eventsDispatcher,
        accountHolders,
        associateVerifiedEmail
    )

    @Bean
    fun mfaMethodsEnrollment(
        issueMfaChallenge: IssueMfaChallenge,
        ticketCreator: TicketCreator,
        ticketRepository: TicketRepository,
        accountHolders: AccountHolders,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        sensitiveDataMaskerResolver: SensitiveDataMaskerResolver,
        associateVerifiedEmail: AssociateVerifiedEmail
    ) = MfaMethodsEnrollment(
        accountHolders,
        ticketCreator,
        ticketRepository,
        issueMfaChallenge,
        mfaAccountMethodsRepository,
        sensitiveDataMaskerResolver,
        associateVerifiedEmail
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
    fun issueMfaChallenge(
        accountHolders: AccountHolders,
        otpMfa: OtpMfa,
        eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        clock: Clock,
        otpConfigurationProperties: OtpConfigurationProperties,
        associateVerifiedEmail: AssociateVerifiedEmail
    ) = IssueMfaChallenge(
        accountHolders, otpMfa, eventsDispatcher, mfaAccountMethodsRepository, clock,
        // a code is valid only for its time to live
        Duration.ofSeconds(otpConfigurationProperties.timeToLiveInSeconds.toLong()),
        associateVerifiedEmail
    )

    @Bean
    fun otpMfaVerifier(
        otpMfa: OtpMfa,
        accountHolders: AccountHolders,
        mfaAccountMethodsRepository: MfaAccountMethodsRepository,
        associateVerifiedEmail: AssociateVerifiedEmail
    ) = OtpMfaVerifier(accountHolders, otpMfa, mfaAccountMethodsRepository, associateVerifiedEmail)
}

@ConfigurationProperties("mfa.otp")
data class OtpConfigurationProperties(val length: Int, val timeToLiveInSeconds: Int)