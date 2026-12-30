package com.vauthenticator.identity.config

import com.vauthenticator.identity.role.domain.AdministrationRequiredException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** The refusals every domain's API can meet. */
@RestControllerAdvice
class ApiExceptionAdvice {

    @ExceptionHandler(JwtAuthenticationRequiredException::class, ClientAppIdMissingException::class)
    fun jwtRequired(ex: RuntimeException) =
        ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").body(ex.message)

    @ExceptionHandler(InsufficientScopeException::class)
    fun insufficientScope(ex: InsufficientScopeException) =
        ResponseEntity.status(HttpStatus.FORBIDDEN).body(ex.message)

    @ExceptionHandler(NotAnAccountHolderException::class)
    fun notAnAccountHolder(ex: NotAnAccountHolderException) =
        ResponseEntity.status(HttpStatus.FORBIDDEN).body(ex.message)

    @ExceptionHandler(AdministrationRequiredException::class)
    fun administrationRequired(ex: AdministrationRequiredException) =
        ResponseEntity.status(HttpStatus.FORBIDDEN).body(ex.message)
}
