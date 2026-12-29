package com.vauthenticator.communication.domain.template

/**
 * Saves the Default Template of every Email Type and SMS Type. It replaces any template already there: the Tenant
 * Setup is meant for a new tenant only.
 */
class SetUpDefaultTemplates(
    private val defaultTemplateReader: DefaultTemplateReader,
    private val templateRepository: TemplateRepository
) {

    fun execute() {
        EMailType.entries.forEach { templateRepository.save(defaultTemplateReader.emailTemplateFor(it)) }
        SmsType.entries.forEach { templateRepository.save(defaultTemplateReader.smsTemplateFor(it)) }
    }
}

/** Reads the Default Templates that ship with this server. */
interface DefaultTemplateReader {
    fun emailTemplateFor(emailType: EMailType): EMailTemplate

    fun smsTemplateFor(smsType: SmsType): SmsTemplate
}
