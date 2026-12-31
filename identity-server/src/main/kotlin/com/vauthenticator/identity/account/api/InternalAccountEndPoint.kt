package com.vauthenticator.identity.account.api

import com.fasterxml.jackson.annotation.JsonInclude
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.UserLocale
import com.vauthenticator.identity.account.domain.emailverification.VerifyEMail
import com.vauthenticator.identity.account.domain.signup.NewAccount
import com.vauthenticator.identity.account.domain.signup.SignUp
import com.vauthenticator.identity.config.InternalAccount
import com.vauthenticator.identity.config.InternalEndPoint
import com.vauthenticator.identity.config.InternalRequestContext
import com.vauthenticator.identity.config.internalRepresentation
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/** What the authorization server asks about accounts, on behalf of the browser it is serving. */
@InternalEndPoint
class InternalAccountEndPoint(
    // never the cached accounts: the authorization server decides a login on the answer
    @Qualifier("liveAccountRepository") private val accountRepository: AccountRepository,
    private val signUp: SignUp,
    private val verifyEMail: VerifyEMail
) {

    @PostMapping("/internal/account-lookup")
    fun lookUp(@RequestBody request: AccountLookupRequest) =
        AccountLookupAnswer(accountRepository.accountFor(request.username)?.internalRepresentation())

    @PostMapping("/internal/signup")
    fun signup(@RequestBody request: InternalSignUpRequest): ResponseEntity<Unit> {
        request.context.actFor()
        signUp.execute(request.clientAppId, request.newAccount())
        return ResponseEntity.status(HttpStatus.CREATED).build()
    }

    @PostMapping("/internal/email-verification")
    fun verifyEMail(@RequestBody request: InternalEMailVerificationRequest): ResponseEntity<Unit> {
        request.context.actFor()
        verifyEMail.execute(request.ticket)
        return ResponseEntity.noContent().build()
    }
}

data class AccountLookupRequest(val username: String) {
    override fun toString(): String = "AccountLookupRequest(*****)"
}

// null when there is no account, and said so
data class AccountLookupAnswer(@field:JsonInclude(JsonInclude.Include.ALWAYS) val account: InternalAccount?)

data class InternalSignUpRequest(
    val email: String,
    val password: String,
    val firstName: String,
    val lastName: String,
    val birthDate: String? = null,
    val phone: String? = null,
    val locale: String? = null,
    val clientAppId: String,
    val context: InternalRequestContext
) {
    fun newAccount() = NewAccount(
        email = email,
        password = password,
        firstName = firstName,
        lastName = lastName,
        birthDate = birthDate?.let { Date.isoDateFor(it) },
        phone = phone?.let { Phone.phoneFor(it) },
        locale = locale?.let { UserLocale.localeFrom(it) }
    )

    override fun toString(): String = "InternalSignUpRequest(*****)"
}

data class InternalEMailVerificationRequest(val ticket: String, val context: InternalRequestContext) {
    override fun toString(): String = "InternalEMailVerificationRequest(*****)"
}
