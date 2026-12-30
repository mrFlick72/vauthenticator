package com.vauthenticator.identity.account.api

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.AdminAccountApiRequest
import com.vauthenticator.identity.account.domain.UpdateAccountAsAdmin
import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.config.clientAppId
import org.springframework.http.ResponseEntity.noContent
import org.springframework.http.ResponseEntity.ok
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import java.time.Instant

private const val READ_ACCOUNT = "admin:account-reader"
private const val SAVE_ACCOUNT = "admin:account-writer"

@RestController
class AdminApiAccountEndPoint(
    private val accountRepository: AccountRepository,
    private val updateAccountAsAdmin: UpdateAccountAsAdmin,
    private val permissions: ApiPermissions
) {

    @GetMapping("/api/admin/accounts/{email}/email")
    fun findAccountFor(authentication: Authentication?, @PathVariable email: String) = run {
        permissions.validate(authentication, READ_ACCOUNT)
        ok(
            accountRepository.accountFor(email)
                ?.let { AdminApiAccountApiConverter.fromDomainToAccountAdminApiRepresentation(it) }
        )
    }

    @PutMapping("/api/admin/accounts")
    fun saveAccount(authentication: Authentication?, @RequestBody representation: AdminAccountApiRequest) = run {
        val token = permissions.validate(authentication, SAVE_ACCOUNT)
        updateAccountAsAdmin.execute(representation, token.clientAppId())
            .let { noContent().build<Unit>() }
    }

}

data class AdminApiAccountApiRepresentation(
    val accountLocked: Boolean = true,
    val enabled: Boolean = true,
    var email: String = "",
    val authorities: Set<String> = setOf(),
    val mandatoryAction: String = AccountMandatoryAction.NO_ACTION.name,
    val lockedUntil: Instant? = null,
    // the account holder's names: the communication server renders a resent welcome with them
    val firstName: String = "",
    val lastName: String = ""
)

object AdminApiAccountApiConverter {
    fun fromDomainToAccountAdminApiRepresentation(domain: Account): AdminApiAccountApiRepresentation =
        AdminApiAccountApiRepresentation(
            !domain.accountNonLocked,
            domain.enabled,
            domain.email,
            domain.authorities,
            domain.mandatoryAction.name,
            domain.lockedUntil,
            domain.firstName,
            domain.lastName
        )

}
