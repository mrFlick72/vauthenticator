package com.vauthenticator.communication.config

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.adapter.template.classpath.ClasspathDefaultTemplateReader
import com.vauthenticator.communication.adapter.template.document.DocumentTemplateRepository
import com.vauthenticator.communication.adapter.template.jinjava.JinjavaTemplateRenderer
import com.vauthenticator.communication.domain.template.SetUpDefaultTemplates
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import com.vauthenticator.communication.management.TenantSetUpEndPoint
import com.vauthenticator.platform.document.domain.DocumentRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class TemplateConfig {

    @Bean
    fun templateRepository(documentRepository: DocumentRepository): TemplateRepository =
        DocumentTemplateRepository(documentRepository)

    @Bean
    fun templateRenderer(): TemplateRenderer = JinjavaTemplateRenderer(Jinjava())

    @Bean
    fun setUpDefaultTemplates(templateRepository: TemplateRepository) =
        SetUpDefaultTemplates(ClasspathDefaultTemplateReader(), templateRepository)

    @Bean
    fun tenantSetUpEndPoint(setUpDefaultTemplates: SetUpDefaultTemplates) = TenantSetUpEndPoint(setUpDefaultTemplates)
}
