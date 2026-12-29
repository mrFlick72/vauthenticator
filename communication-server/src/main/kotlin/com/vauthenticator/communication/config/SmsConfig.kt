package com.vauthenticator.communication.config

import com.vauthenticator.communication.adapter.sms.sns.SnsSmsDelivery
import com.vauthenticator.communication.domain.sms.SendSms
import com.vauthenticator.communication.domain.template.TemplateRenderer
import com.vauthenticator.communication.domain.template.TemplateRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import software.amazon.awssdk.services.sns.SnsClient

@Configuration(proxyBeanMethods = false)
class SmsConfig {

    @Bean
    fun sendSms(templateRepository: TemplateRepository, templateRenderer: TemplateRenderer, snsClient: SnsClient) =
        SendSms(templateRepository, templateRenderer, SnsSmsDelivery(snsClient))
}
