package com.vauthenticator.server.oidc.userinfo

import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.token.ClaimsNotFoundException
import org.springframework.security.oauth2.core.oidc.OidcUserInfo
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext
import java.time.LocalDateTime
import java.time.ZoneOffset


open class UserInfoEnhancer(private val accountHolders: AccountHolders) {

    open fun oidcUserInfoFrom(principal: OidcUserInfoAuthenticationContext): OidcUserInfo =
        accountHolders.find(userName(principal))
            ?.let { account ->
                val claims = mutableMapOf<String, Any>()

                RoleClaimsProvider(account, claims)
                OpenIdClaimsProvider(account, claims)
                EmailClaimsProvider(account, claims)
                ProfileClaimsProvider(account, claims)
                OidcUserInfo(claims)
            } ?: throw NoSuchElementException()

}


typealias ClaimsProvider = (AccountHolder, MutableMap<String, Any>) -> MutableMap<String, Any>


object RoleClaimsProvider : ClaimsProvider {
    override fun invoke(account: AccountHolder, claims: MutableMap<String, Any>): MutableMap<String, Any> {
        claims["authorities"] = account.authorities
        return claims
    }

}

object EmailClaimsProvider : ClaimsProvider {
    override fun invoke(account: AccountHolder, claims: MutableMap<String, Any>): MutableMap<String, Any> {
        claims["email"] = account.email
        claims["email_verified"] = true
        return claims
    }

}


object ProfileClaimsProvider : ClaimsProvider {
    override fun invoke(account: AccountHolder, claims: MutableMap<String, Any>): MutableMap<String, Any> {
        claims["name"] = "${account.firstName} ${account.lastName}"
        claims["given_name"] = account.firstName
        claims["family_name"] = account.lastName
        claims["middle_name"] = ""
        claims["updated_at"] = LocalDateTime.now().toEpochSecond(ZoneOffset.UTC)

        account.phone?.let {
            claims["phone_number"] = it
            claims["phone_number_verified"] = true
        }
        account.birthDate?.let {
            claims["birthdate"] = it
        }
        account.locale?.let {
            claims["locale"] = it
        }
        return claims
    }

}

object OpenIdClaimsProvider : ClaimsProvider {
    override fun invoke(account: AccountHolder, claims: MutableMap<String, Any>): MutableMap<String, Any> {
        claims["sub"] = account.email
        return claims
    }

}

fun userName(principal: OidcUserInfoAuthenticationContext) =
    (principal.authorization.accessToken?.claims?.get("sub") ?: throw ClaimsNotFoundException("sub claims not found")) as String
