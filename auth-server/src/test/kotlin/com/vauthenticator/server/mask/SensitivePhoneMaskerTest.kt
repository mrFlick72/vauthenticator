package com.vauthenticator.server.mask

import com.vauthenticator.server.support.AccountTestFixture.anAccountHolderWithPhoneNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SensitivePhoneMaskerTest {
    private val accountPhone = anAccountHolderWithPhoneNumber().phone

    private val uut = SensitivePhoneMasker()

    @Test
    fun `when a sensitive phone number is masked`() {
        val expected = "+39 339xxxxx223"
        val actual = accountPhone?.let { uut.mask(accountPhone) }

        assertEquals(expected, actual)
    }
}