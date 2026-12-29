package com.vauthenticator.communication.adapter.template.jinjava

import com.hubspot.jinjava.Jinjava
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class JinjavaTemplateRendererTest {

    private val uut = JinjavaTemplateRenderer(Jinjava())

    @Test
    fun `placeholders are filled with their values`() {
        assertThat(
            uut.render(
                "hi {{ firstName }}, reset your password <a href='{{ resetPasswordLink }}'>here</a>",
                mapOf("firstName" to "Jane", "resetPasswordLink" to "https://auth/reset/t")
            )
        ).isEqualTo("hi Jane, reset your password <a href='https://auth/reset/t'>here</a>")
    }

    @Test
    fun `a template can use every placeholder type the account sends`() {
        assertThat(
            uut.render(
                "{% if enabled %}enabled{% endif %}:{% for a in authorities %}{{ a }} {% endfor %}",
                mapOf("enabled" to true, "authorities" to listOf("ROLE_USER", "VAUTHENTICATOR_ADMIN"))
            )
        ).isEqualTo("enabled:ROLE_USER VAUTHENTICATOR_ADMIN ")
    }
}
