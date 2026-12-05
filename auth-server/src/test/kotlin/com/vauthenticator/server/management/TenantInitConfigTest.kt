package com.vauthenticator.server.management

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.AccountRepositoryConfig
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.KeyStorage
import com.vauthenticator.server.management.init.AccountSetUpJob
import com.vauthenticator.server.management.init.ClientApplicationSetUpJob
import com.vauthenticator.server.management.init.TenantSetUpEndPoint
import com.vauthenticator.platform.document.adapter.FileSystemDocumentRepository
import com.vauthenticator.platform.document.domain.DocumentRepository
import com.vauthenticator.server.page.domain.PageDocumentType
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import com.vauthenticator.server.oauth2.clientapp.ClientApplicationRepositoryConfig
import com.vauthenticator.server.page.PageConfig
import com.vauthenticator.server.page.domain.Page
import com.vauthenticator.server.page.domain.PageLocation
import com.vauthenticator.server.password.domain.PasswordPolicy
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.role.domain.RoleRepository
import com.vauthenticator.server.support.RepositoryConfigContextRunner.aRepositoryConfigContextRunner
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.security.core.context.SecurityContextHolder

class TenantInitConfigTest {

    @TempDir
    lateinit var documentBasePath: Path

    private val documentRepository by lazy { FileSystemDocumentRepository(documentBasePath.toString()) }

    private val contextRunner get() = aRepositoryConfigContextRunner(
        AccountRepositoryConfig::class.java,
        ClientApplicationRepositoryConfig::class.java,
        TenantInitConfig::class.java,
        PageConfig::class.java
    )
        .withPropertyValues("key.master-key.id=a-master-key")
        .withBean(RoleRepository::class.java, { mockk<RoleRepository>(relaxed = true) })
        .withBean(PasswordPolicy::class.java, { mockk<PasswordPolicy>(relaxed = true) })
        .withBean(VAuthenticatorPasswordEncoder::class.java, { mockk<VAuthenticatorPasswordEncoder>(relaxed = true) })
        .withBean(EventsDispatcher::class.java, { mockk<EventsDispatcher<VAuthenticatorEvent>>(relaxed = true) })
        .withBean(KeyStorage::class.java, { mockk<KeyStorage>(relaxed = true) })
        .withBean(KeyRepository::class.java, { mockk<KeyRepository>(relaxed = true) })
        .withBean(DocumentRepository::class.java, { documentRepository })

    @Test
    fun `tenant setup creates the first administrator account and client app without a caller`() {
        SecurityContextHolder.clearContext()

        contextRunner.run { context ->
            assertThat(context).hasNotFailed()

            context.getBean(AccountSetUpJob::class.java).execute()
            context.getBean(ClientApplicationSetUpJob::class.java).execute()
        }
    }

    @Test
    fun `tenant setup gives a new tenant the default pages and no templates, which are the communication server's`() {
        SecurityContextHolder.clearContext()

        contextRunner.run { context ->
            context.getBean(TenantSetUpEndPoint::class.java).tenantInit()

            listOf("email/templates/welcome.html", "sms/templates/mfa-challenge.txt").forEach {
                assertThat(documentBasePath.resolve(it)).doesNotExist()
            }
            val pageLocation = context.getBean(PageLocation::class.java)
            Page.entries.forEach {
                assertThat(
                    documentRepository.loadDocument(PageDocumentType.STATIC_ASSET.content, pageLocation.pathOf(it.bundle)).content
                ).isNotEmpty()
            }
        }
    }
}
