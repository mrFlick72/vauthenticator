package com.vauthenticator.server.management

import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.KeyStorage
import com.vauthenticator.server.management.cleanup.DatabaseTtlEntryCleanJob
import com.vauthenticator.server.management.cleanup.DatabaseTtlEntryCleanJobEndPoint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import com.vauthenticator.server.management.init.*
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationAdministration
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.page.domain.PageLocation
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.role.domain.Administration
import org.springframework.beans.factory.annotation.Value
import java.time.Clock

/**
 * Tenant setup creates the first client app with the Full-Access Scope, with no caller (ADR 0017). This is private to
 * this file, so only TenantInitConfig can use it; `AdministrationArchitectureTest` fails the build if anything else
 * decides who is an Administrator.
 */
private object TenantSetUpAdministration : Administration {
    override fun isAdministrator() = true
}

@Configuration(proxyBeanMethods = false)
class TenantInitConfig {

    // the one ClientApplicationAdministration wired on TenantSetUpAdministration (ADR 0017): keep it inside this config
    @Bean
    fun clientApplicationSetUpJob(
        clientApplicationRepository: ClientApplicationRepository,
        passwordEncoder: VAuthenticatorPasswordEncoder,
        tenantSetUpProperties: TenantSetUpProperties
    ) = ClientApplicationSetUpJob(
        clientApplicationRepository,
        ClientApplicationAdministration(TenantSetUpAdministration),
        passwordEncoder,
        tenantSetUpProperties.managementUi.toManagementUiUris(),
        tenantSetUpProperties.communicationServer.clientSecret
    )

    @Bean
    fun keySetUpJob(
        @Value("\${key.master-key.id}") maserKid: String,
        keyStorage: KeyStorage,
        keyRepository: KeyRepository
    ) = KeySetUpJob(
        maserKid, keyStorage, keyRepository
    )

    @Bean
    fun defaultPageSetUpJob(documentRepository: DocumentRepository, pageLocation: PageLocation) =
        DefaultPageSetUpJob(documentRepository, pageLocation)

    @Bean
    fun tenantSetUpEndPoint(
        clientApplicationSetUpJob: ClientApplicationSetUpJob,
        keySetUpJob: KeySetUpJob,
        defaultPageSetUpJob: DefaultPageSetUpJob
    ) =
        TenantSetUpEndPoint(
            clientApplicationSetUpJob,
            keySetUpJob,
            defaultPageSetUpJob
        )

    @Bean
    fun databaseTtlEntryCleanJob(
        jdbcClient: JdbcClient
    ) = DatabaseTtlEntryCleanJob(jdbcClient, Clock.systemUTC())

    @Bean
    fun databaseTtlEntryCleanJobEndPoint(databaseTtlEntryCleanJob: DatabaseTtlEntryCleanJob) =
        DatabaseTtlEntryCleanJobEndPoint(databaseTtlEntryCleanJob)
}