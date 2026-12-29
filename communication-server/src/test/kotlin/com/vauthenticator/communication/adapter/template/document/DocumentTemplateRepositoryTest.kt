package com.vauthenticator.communication.adapter.template.document

import com.vauthenticator.communication.adapter.template.document.DocumentTemplateRepository
import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsType
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.communication.management.DefaultTemplateSetUpJob
import com.vauthenticator.platform.document.adapter.FileSystemDocumentRepository
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.core.io.ClassPathResource
import java.nio.file.Files
import java.nio.file.Path

class DocumentTemplateRepositoryTest {

    @Test
    fun `a template is kept where the authorization server kept it, so a tenant's templates copy over as they are`(
        @TempDir storage: Path
    ) {
        val uut = DocumentTemplateRepository(FileSystemDocumentRepository(storage.toString()))

        uut.save(EMailTemplate(EMailType.WELCOME, "hi {{ firstName }}"))

        assertThat(storage.resolve("email/templates/welcome.html")).hasContent("hi {{ firstName }}")
        assertThat(uut.emailTemplateFor(EMailType.WELCOME).body).isEqualTo("hi {{ firstName }}")
    }

    @Test
    fun `a template that was never saved is not set up`(@TempDir storage: Path) {
        val uut = DocumentTemplateRepository(FileSystemDocumentRepository(storage.toString()))

        assertThatThrownBy { uut.smsTemplateFor(SmsType.MFA) }.isInstanceOf(TemplateNotSetUpException::class.java)
    }

    @Test
    fun `the tenant setup saves every Default Template exactly as shipped`(@TempDir storage: Path) {
        DefaultTemplateSetUpJob(DocumentTemplateRepository(FileSystemDocumentRepository(storage.toString()))).execute()

        EMailType.entries.forEach { assertShipped(storage, "email", it.path) }
        SmsType.entries.forEach { assertShipped(storage, "sms", it.path) }
    }

    private fun assertShipped(storage: Path, folder: String, path: String) {
        val shipped = ClassPathResource("communication/default/$folder/${path.substringAfterLast("/")}").contentAsByteArray
        assertThat(Files.readAllBytes(storage.resolve("$folder/$path"))).isEqualTo(shipped)
    }
}
