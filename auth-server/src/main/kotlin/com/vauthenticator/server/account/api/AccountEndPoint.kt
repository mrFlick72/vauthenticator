package com.vauthenticator.server.account.api

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.NewAccount
import com.vauthenticator.server.oauth2.clientapp.domain.Scope
import com.vauthenticator.server.oauth2.clientapp.domain.Scopes
import com.vauthenticator.server.role.domain.PermissionValidator
import jakarta.servlet.http.HttpSession
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.status
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.SessionAttributes

/** The signup of the sign-up page: for the client app of the session only, an access token changes nothing. */
@RestController
@SessionAttributes("clientId")
class AccountEndPoint(
    private val permissionValidator: PermissionValidator,
    private val accountFlows: AccountFlows
) {

    @PostMapping("/api/accounts")
    fun signup(session: HttpSession, @RequestBody representation: SignUpRepresentation): ResponseEntity<Unit> {
        val clientAppId = permissionValidator.validate(session, Scopes.from(Scope.SIGN_UP))
        accountFlows.signUp(newAccountFrom(representation), clientAppId)
        return status(HttpStatus.CREATED).build()
    }

    private fun newAccountFrom(representation: SignUpRepresentation) = NewAccount(
        email = representation.email,
        password = representation.password,
        firstName = representation.firstName,
        lastName = representation.lastName,
        birthDate = representation.birthDate,
        phone = representation.phone,
        locale = representation.locale
    )
}

// no roles or groups: a signup never says which the account gets, so they are ignored like any unknown field
@JsonIgnoreProperties(ignoreUnknown = true)
data class SignUpRepresentation(
    var email: String = "",
    var password: String = "",
    var firstName: String = "",
    var lastName: String = "",
    var birthDate: String = "",
    var phone: String = "",
    var locale: String = ""
)
