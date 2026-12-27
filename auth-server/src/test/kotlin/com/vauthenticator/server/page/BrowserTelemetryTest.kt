package com.vauthenticator.server.page

import com.vauthenticator.server.page.domain.Page
import com.vauthenticator.server.web.BaseUiModelInjector
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.stereotype.Controller
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.view.ThymeleafViewResolver
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import tools.jackson.databind.ObjectMapper
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.io.path.walk

class BrowserTelemetryTest {

    private val objectMapper = ObjectMapper()

    @Test
    fun `without a collector telemetry is off`() {
        assertThat(telemetry(BrowserTelemetryProperties()).enabled).isFalse()
    }

    @Test
    fun `the script is told the page by name`() {
        val telemetry = telemetry(BrowserTelemetryProperties("https://collector.example.com", 0.5, "example.com", "my-key_1"))

        val settings = objectMapper.readTree(telemetry.settingsFor(Page.RESET_PASSWORD.bundle))

        assertThat(telemetry.enabled).isTrue()
        assertThat(settings["collector"].asString()).isEqualTo("https://collector.example.com")
        assertThat(settings["version"].asString()).isEqualTo("0.11")
        assertThat(settings["samplingRate"].asDouble()).isEqualTo(0.5)
        assertThat(settings["visitDomain"].asString()).isEqualTo("example.com")
        assertThat(settings["ingestKey"].asString()).isEqualTo("my-key_1")
        assertThat(settings["page"].asString()).isEqualTo("reset password")
        assertThat(objectMapper.readTree(telemetry.settingsFor("custom.js"))["page"].asString()).isEqualTo("unknown")
    }

    @Test
    fun `a rate that is not a share stops the startup`() {
        assertThatThrownBy { BrowserTelemetryProperties("https://collector.example.com", 1.5) }
            .hasMessageContaining("browser-telemetry.sampling-rate")
    }

    @Test
    fun `an ingest key with other characters stops the startup`() {
        assertThatThrownBy { BrowserTelemetryProperties("https://collector.example.com", ingestKey = "a key") }
            .hasMessageContaining("browser-telemetry.ingest-key")
    }

    @ParameterizedTest
    @ValueSource(strings = ["template", "error-template"])
    fun `a template loads the script before the page, with its settings`(template: String) {
        val page = render(template, BrowserTelemetryProperties("https://collector.example.com"))

        assertThat(page).contains("""src="/telemetry/vauthenticator-telemetry.js?v=0.11"""")
            .contains("&quot;page&quot;:&quot;login&quot;")
        assertThat(page.indexOf("vauthenticator-telemetry.js")).isLessThan(page.indexOf("login_bundle.js"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["template", "error-template"])
    fun `a template loads nothing more when telemetry is off`(template: String) {
        assertThat(render(template, BrowserTelemetryProperties())).contains("login_bundle.js").doesNotContain("telemetry.js")
    }

    /** A call that is missing is reported as `unknown`: whoever adds one to a page finds out here. */
    @Test
    fun `every call the pages make is in the list`() {
        val calls = Path.of("src/main/frontend/app").walk()
            .filter { it.extension in setOf("ts", "tsx") }
            .flatMap { file -> Regex("""\bfetch\(\s*(.{0,200})""").findAll(file.readText()).map { it.groupValues[1] } }
            .map { argument ->
                val path = Regex("""^["'`](/[^"'`?]*)""").find(argument)?.groupValues?.get(1)
                    ?: throw AssertionError("write the path in the fetch, so that this test can read it: fetch($argument")
                path.replace(Regex("""\$\{[^}]*}"""), "{}")
            }
            .toSet()

        val known = BrowserTelemetry.CALLS.map { it.replace(Regex("""\{[^}]*}"""), "{}") }
        assertThat(calls).containsExactlyInAnyOrderElementsOf(known)
    }

    private fun telemetry(properties: BrowserTelemetryProperties) = BrowserTelemetry(properties, "0.11", objectMapper)

    private fun render(template: String, properties: BrowserTelemetryProperties): String {
        val templates = ClassLoaderTemplateResolver().apply { prefix = "templates/"; suffix = ".html" }
        val views = ThymeleafViewResolver().apply { templateEngine = SpringTemplateEngine().apply { setTemplateResolver(templates) } }
        return MockMvcBuilders.standaloneSetup(AnyPageController())
            .setControllerAdvice(BaseUiModelInjector("https://assets.example.com", telemetry(properties)))
            .setViewResolvers(views)
            .build()
            .perform(get("/page/$template"))
            .andReturn().response.contentAsString
    }

    @Controller
    class AnyPageController {
        @GetMapping("/page/{template}")
        fun page(@PathVariable template: String, model: Model): String {
            model.addAttribute("assetBundle", Page.LOGIN.bundle)
            return template
        }
    }
}
