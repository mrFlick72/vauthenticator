package com.vauthenticator.communication.api

import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsType
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.communication.domain.template.TemplateRepository
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestController
class EMailTemplateEndPoint(
    private val templateRepository: TemplateRepository,
    private val permissions: ApiPermissions
) {

    @GetMapping("/api/email-template/{emailType}")
    fun getMailTemplate(
        authentication: Authentication?,
        @PathVariable emailType: EMailType
    ): ResponseEntity<EMailTemplateRepresentation> {
        permissions.validate(authentication, EMAIL_TEMPLATE_READER)
        return ResponseEntity.ok(templateRepository.emailTemplateFor(emailType).toRepresentation())
    }

    @PutMapping("/api/email-template")
    fun saveMailTemplate(
        authentication: Authentication?,
        @RequestBody request: EMailTemplateRepresentation
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, EMAIL_TEMPLATE_WRITER)
        templateRepository.save(request.toDomain())
        return ResponseEntity.noContent().build()
    }
}

@RestController
class SmsTemplateEndPoint(
    private val templateRepository: TemplateRepository,
    private val permissions: ApiPermissions
) {

    @GetMapping("/api/sms-template/{smsType}")
    fun getSmsTemplate(
        authentication: Authentication?,
        @PathVariable smsType: SmsType
    ): ResponseEntity<SmsTemplateRepresentation> {
        permissions.validate(authentication, SMS_TEMPLATE_READER)
        return ResponseEntity.ok(templateRepository.smsTemplateFor(smsType).toRepresentation())
    }

    @PutMapping("/api/sms-template")
    fun saveSmsTemplate(
        authentication: Authentication?,
        @RequestBody request: SmsTemplateRepresentation
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, SMS_TEMPLATE_WRITER)
        templateRepository.save(request.toDomain())
        return ResponseEntity.noContent().build()
    }
}

@RestControllerAdvice
class TemplateApiExceptionAdvice {

    @ExceptionHandler(JwtAuthenticationRequiredException::class)
    fun jwtRequired(ex: JwtAuthenticationRequiredException) =
        ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").body(ex.message)

    @ExceptionHandler(InsufficientScopeException::class)
    fun insufficientScope(ex: InsufficientScopeException) =
        ResponseEntity.status(HttpStatus.FORBIDDEN).body(ex.message)

    @ExceptionHandler(TemplateNotSetUpException::class)
    fun templateNotSetUp(ex: TemplateNotSetUpException) =
        ResponseEntity.status(HttpStatus.NOT_FOUND).body(ex.message)
}
