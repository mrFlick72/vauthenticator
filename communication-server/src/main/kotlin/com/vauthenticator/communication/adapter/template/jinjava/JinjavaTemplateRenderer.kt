package com.vauthenticator.communication.adapter.template.jinjava

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.domain.template.TemplateRenderer

class JinjavaTemplateRenderer(private val engine: Jinjava) : TemplateRenderer {
    override fun render(template: String, placeholders: Map<String, Any>): String =
        engine.render(template, placeholders)
}
