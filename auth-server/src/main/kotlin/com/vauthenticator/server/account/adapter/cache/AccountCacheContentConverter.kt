package com.vauthenticator.server.account.adapter.cache

import com.vauthenticator.platform.cache.CacheContentConverter
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountMandatoryAction
import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.UserLocale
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
                    password = it["password"] as String,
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
                "password" to source.password,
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
