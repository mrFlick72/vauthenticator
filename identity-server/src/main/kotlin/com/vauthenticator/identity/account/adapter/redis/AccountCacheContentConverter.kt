package com.vauthenticator.identity.account.adapter.redis

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountMandatoryAction
import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.UserLocale
import com.vauthenticator.platform.cache.CacheContentConverter
import tools.jackson.databind.ObjectMapper
import java.time.Instant

class AccountCacheContentConverter(private val objectMapper: ObjectMapper) : CacheContentConverter<Account> {
    override fun getObjectFromCacheContentFor(cacheContent: String): Account =
        objectMapper.readValue(cacheContent, Map::class.java)
            .let {
                Account(
                    accountNonExpired = it["accountNonExpired"] as Boolean,
                    accountNonLocked = it["accountNonLocked"] as Boolean,
                    credentialsNonExpired = it["credentialsNonExpired"] as Boolean,
                    enabled = it["enabled"] as Boolean,
                    username = it["username"] as String,
                    authorities = (it["authorities"] as List<String>).toSet(),
                    groups = (it["groups"] as List<String>).toSet(),
                    email = it["email"] as String,
                    emailVerified = it["emailVerified"] as Boolean,
                    firstName = it["firstName"] as String,
                    lastName = it["lastName"] as String,
                    birthDate = Date.isoDateFor(it["birthDate"] as String),
                    phone = Phone.phoneFor(it["phone"] as String),
                    locale = UserLocale.localeFrom(
                        (it["locale"] as String)
                    ),
                    mandatoryAction = AccountMandatoryAction.valueOf(
                        it["mandatory_action"] as String
                    ),
                    lockedUntil = (it["lockedUntil"] as String?)?.let { lockedUntil -> Instant.parse(lockedUntil) }
                )
            }


    override fun loadableContentIntoCacheFor(source: Account): String =
        objectMapper.writeValueAsString(
            mapOf(
                "accountNonExpired" to source.accountNonExpired,
                "accountNonLocked" to source.accountNonLocked,
                "credentialsNonExpired" to source.credentialsNonExpired,
                "enabled" to source.enabled,
                "username" to source.username,
                "authorities" to source.authorities,
                "groups" to source.groups,
                "email" to source.email,
                "emailVerified" to source.emailVerified,
                "firstName" to source.firstName,
                "lastName" to source.lastName,
                "birthDate" to source.birthDate?.iso8601FormattedDate().orEmpty(),
                "phone" to source.phone?.formattedPhone().orEmpty(),
                "locale" to source.locale?.formattedLocale().orEmpty(),
                "mandatory_action" to source.mandatoryAction.name,
                "lockedUntil" to source.lockedUntil?.toString()
            )
        )

}
