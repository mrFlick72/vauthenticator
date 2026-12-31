package com.vauthenticator.server.account.api

import com.vauthenticator.server.account.domain.AccountMandatoryAction.NO_ACTION
import com.vauthenticator.server.account.api.SignUpAccountConverter.fromRepresentationToSignedUpAccount
import com.vauthenticator.server.account.domain.*
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.extentions.clientAppId
import com.vauthenticator.server.extentions.oauth2ClientId
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.role.domain.PermissionValidator
import jakarta.servlet.http.HttpSession
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.status
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.web.bind.annotation.*

@RestController
@SessionAttributes("clientId")
class AccountEndPoint(
    private val permissionValidator: PermissionValidator,
    private val accountFlows: AccountFlows,
    private val saveAccount: SaveAccount
) {
    val logger: Logger = LoggerFactory.getLogger(AccountEndPoint::class.java)

    @PostMapping("/api/accounts")
    fun signup(
        session: HttpSession,
        authentication: Authentication?,
        @RequestBody representation: AccountRepresentation
    ): ResponseEntity<Unit> {
        permissionValidator.validate(authentication, session, Scopes.from(Scope.SIGN_UP))
        accountFlows.signUp(
            newAccountFrom(representation),
            clientAppIdFrom(authentication, session) ?: throw IllegalStateException("client app id not found")
        )
        return status(HttpStatus.CREATED).build()
    }

    // the request's roles and groups are left out: a sign-up gives none
    private fun newAccountFrom(representation: AccountRepresentation) = NewAccount(
        email = representation.email,
        password = representation.password,
        firstName = representation.firstName,
        lastName = representation.lastName,
        birthDate = representation.birthDate,
        phone = representation.phone,
        locale = representation.locale
    )

    private fun clientAppIdFrom(
        authentication: Authentication?,
        session: HttpSession
    ): ClientAppId? =
        (authentication as? JwtAuthenticationToken)?.clientAppId() ?: session.oauth2ClientId()

    @PutMapping("/api/accounts")
    fun save(
        authentication: Authentication?,
        @RequestBody representation: AccountRepresentation
    ): ResponseEntity<Unit> {
        //todo check if it can be optimized
        val principal = permissionValidator.jwtAuthenticationOf(authentication)
        logWarningForNotEmptyUserNameInRequestBodyFor(representation)
        val incompleteAccount = fromRepresentationToSignedUpAccount(representation)
        return saveAccount.execute(principal, incompleteAccount)
            .let { ResponseEntity.noContent().build() }
    }

    private fun logWarningForNotEmptyUserNameInRequestBodyFor(representation: AccountRepresentation) {
        if (representation.email.isNotEmpty()) {
            logger.warn("there is an email in the body.............. the account to update is always the one of the access token identity")
        }
    }

    @ExceptionHandler(AccountOwnershipException::class)
    fun accountOwnershipExceptionHandler(): ResponseEntity<Unit> =
        status(HttpStatus.FORBIDDEN).build()

}


data class AccountRepresentation(
    var email: String = "",
    var password: String = "",
    var firstName: String = "",
    var lastName: String = "",
    var birthDate: String = "",
    var phone: String = "",
    var locale: String = "",
    val authorities: List<String> = emptyList(),
    val groups: List<String> = emptyList()
)

object SignUpAccountConverter {
    fun fromRepresentationToSignedUpAccount(representation: AccountRepresentation): Account =
        Account(
            accountNonExpired = true,
            accountNonLocked = false,
            credentialsNonExpired = true,
            enabled = false,
            emailVerified = false,
            username = representation.email,
            password = representation.password,
            firstName = representation.firstName,
            lastName = representation.lastName,
            email = representation.email,
            authorities = representation.authorities.toSet(),
            groups = representation.groups.toSet(),
            birthDate = Date.isoDateFor(representation.birthDate),
            phone = Phone.phoneFor(representation.phone),
            locale = UserLocale.localeFrom(representation.locale),
            mandatoryAction = NO_ACTION
        )
}
