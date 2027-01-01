package com.vauthenticator.server.account.domain

import java.util.Locale

data class UserLocale(val locale: Locale) {

    fun formattedLocale(): String = locale.toLanguageTag()

    companion object {
        fun localeFrom(lang: String): UserLocale? =
            Locale.forLanguageTag(lang).takeUnless { it.toLanguageTag() == "und" }?.let(::UserLocale)
    }
}
