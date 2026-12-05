package com.vauthenticator.communication.template.adapter

import com.hubspot.jinjava.Jinjava
import com.vauthenticator.communication.template.domain.TemplateRenderer

class JinjavaTemplateRenderer(private val engine: Jinjava) : TemplateRenderer {
    override fun render(template: String, placeholders: Map<String, String>): String =
        engine.render(template, placeholders)
}
