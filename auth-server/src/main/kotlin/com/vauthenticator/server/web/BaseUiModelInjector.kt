package com.vauthenticator.server.web

import com.vauthenticator.server.page.BrowserTelemetry
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute

@ControllerAdvice
class BaseUiModelInjector(
    @Value("\${assetServer.baseUrl:http://local.api.vauthenticator.com:\${server.port}/static/content/asset}") private val assetServerBaseUrl: String,
    private val browserTelemetry: BrowserTelemetry
) {

    @ModelAttribute("assetServerBaseUrl")
    fun assetServerBaseUrl() = assetServerBaseUrl

    @ModelAttribute("browserTelemetry")
    fun browserTelemetry() = browserTelemetry

}