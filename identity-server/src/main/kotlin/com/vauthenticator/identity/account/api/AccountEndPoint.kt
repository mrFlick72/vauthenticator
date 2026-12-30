package com.vauthenticator.identity.account.api

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.vauthenticator.identity.account.domain.*
import com.vauthenticator.identity.account.domain.AccountMandatoryAction.NO_ACTION
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.config.accountHolder
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*

@RestController
class AccountEndPoint(
    private val permissions: ApiPermissions,
    private val saveAccount: SaveAccount
) {
    private val logger = LoggerFactory.getLogger(AccountEndPoint::class.java)

    @PutMapping("/api/accounts")
    fun save(
        authentication: Authentication?,
        @RequestBody representation: AccountRepresentation
    ): ResponseEntity<Unit> {
        val userName = permissions.jwtAuthenticationOf(authentication).accountHolder()
        logWarningForNotEmptyUserNameInRequestBodyFor(representation)
        saveAccount.execute(userName, AccountRepresentationConverter.fromRepresentationToAccount(representation))
        return ResponseEntity.noContent().build()
    }

    private fun logWarningForNotEmptyUserNameInRequestBodyFor(representation: AccountRepresentation) {
        if (representation.email.isNotEmpty()) {
            logger.warn("there is an email in the body: the account to update is always the one of the access token")
        }
    }

    @ExceptionHandler(AccountOwnershipException::class)
    fun accountOwnershipExceptionHandler(): ResponseEntity<Unit> =
        ResponseEntity.status(HttpStatus.FORBIDDEN).build()

}

// unknown fields are ignored
@JsonIgnoreProperties(ignoreUnknown = true)
data class AccountRepresentation(
    var email: String = "",
    var firstName: String = "",
    var lastName: String = "",
    var birthDate: String = "",
    var phone: String = "",
    var locale: String = ""
)

object AccountRepresentationConverter {
    fun fromRepresentationToAccount(representation: AccountRepresentation): Account =
        Account(
            accountNonExpired = true,
            accountNonLocked = false,
            credentialsNonExpired = true,
            enabled = false,
            emailVerified = false,
            username = representation.email,
            firstName = representation.firstName,
            lastName = representation.lastName,
            email = representation.email,
            authorities = emptySet(),
            groups = emptySet(),
            birthDate = Date.isoDateFor(representation.birthDate),
            phone = Phone.phoneFor(representation.phone),
            locale = UserLocale.localeFrom(representation.locale),
            mandatoryAction = NO_ACTION
        )
}
