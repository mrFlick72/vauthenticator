package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.domain.AccountHolder
import tools.jackson.databind.JsonNode

// strict on purpose: a token without groups or a skipped password change must not come from a field that is not there
fun JsonNode.accountHolder() = AccountHolder(
    username = text("username"),
    email = text("email"),
    emailVerified = flag("emailVerified"),
    firstName = text("firstName"),
    lastName = text("lastName"),
    birthDate = optionalText("birthDate"),
    phone = optionalText("phone"),
    locale = optionalText("locale"),
    authorities = texts("authorities"),
    groups = texts("groups"),
    enabled = flag("enabled"),
    accountNonLocked = flag("accountNonLocked"),
    mandatoryAction = oneOf("mandatoryAction")
)

inline fun <reified T : Enum<T>> JsonNode.oneOf(field: String): T =
    text(field).let { value -> enumValues<T>().find { it.name == value } } ?: throw UnreadableAnswerException(field)

fun JsonNode.text(field: String): String = optionalText(field) ?: throw UnreadableAnswerException(field)

private fun JsonNode.optionalText(field: String): String? = get(field)?.takeUnless { it.isNull }?.stringOrFail(field)

private fun JsonNode.texts(field: String): Set<String> =
    // a LinkedHashSet: the groups end up in the stored authorizations, which cannot read a singleton set back
    get(field)?.takeIf { it.isArray }?.values()?.mapTo(LinkedHashSet()) { it.stringOrFail(field) }
        ?: throw UnreadableAnswerException(field)

private fun JsonNode.flag(field: String): Boolean =
    get(field)?.takeIf { it.isBoolean }?.booleanValue() ?: throw UnreadableAnswerException(field)

private fun JsonNode.stringOrFail(field: String): String =
    takeIf { it.isString }?.stringValue() ?: throw UnreadableAnswerException(field)
