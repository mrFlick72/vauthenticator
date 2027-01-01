package com.vauthenticator.server.account.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class NewAccountTest {

    private val longest = "a".repeat(255)

    @Test
    fun `the longest values an account can have`() {
        assertThatCode { aNewAccount(email = longest, firstName = longest, lastName = longest) }.doesNotThrowAnyException()
        assertThatCode { aNewAccount(firstName = "\uD83D\uDE00".repeat(255)) }.doesNotThrowAnyException()
        assertThatCode { aNewAccount(phone = "+39 333 " + "1".repeat(22), locale = "zh-Hant-TW") }.doesNotThrowAnyException()
    }

    @Test
    fun `a value no account can have is refused, without quoting it`() {
        mapOf<() -> NewAccount, String>(
            { aNewAccount(email = "") } to "email",
            { aNewAccount(email = longest + "a") } to "email",
            { aNewAccount(email = "a\u0000b") } to "email",
            { aNewAccount(firstName = longest + "a") } to "firstName",
            { aNewAccount(lastName = "a\u0000b") } to "lastName",
            { aNewAccount(phone = "+39 333 " + "1".repeat(23)) } to "phone",
            { aNewAccount(phone = "+39 3\u00003 1234567") } to "phone",
            { aNewAccount(locale = "sl-rozaj-biske-1994") } to "locale"
        ).forEach { (create, field) ->
            assertThatThrownBy { create() }
                .isInstanceOf(InvalidAccountValueException::class.java)
                .hasMessage("no account can have this $field")
        }
    }

    @Test
    fun `a phone and a locale that cannot be read are left out, however long`() {
        val newAccount = aNewAccount(phone = longest, locale = longest)

        assertThat(newAccount.phone).isEqualTo(longest)
    }

    private fun aNewAccount(
        email: String = "jane@example.com", firstName: String = "Jane", lastName: String = "Doe",
        phone: String? = null, locale: String? = null
    ) = NewAccount(email, "a-password", firstName, lastName, null, phone, locale)
}
