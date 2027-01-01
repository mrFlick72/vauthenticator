package com.vauthenticator.server.i18n

import com.vauthenticator.server.web.CurrentHttpServletRequestService
import com.vauthenticator.platform.i18n.I18nMessageRepository
import jakarta.servlet.http.HttpServletRequest
import org.springframework.ui.Model
import org.springframework.web.servlet.LocaleResolver
import tools.jackson.databind.ObjectMapper


class I18nMessageInjector(
    private val localeResolver: LocaleResolver,
    private val objectMapper: ObjectMapper,
    private val i18nMessageRepository: I18nMessageRepository,
    private val currentHttpServletRequestService: CurrentHttpServletRequestService
) {
    fun setMessagedFor(
        i18nScope: I18nScope,
        model: Model
    ) {
        val httpServletRequest = currentHttpServletRequestService.getServletRequest()
        val userLang = localeResolver.resolveLocale(httpServletRequest).toLanguageTag()
        val i18nMessages = i18nMessageRepository.getMessagedFor(i18nScope.prefix, userLang)
        model.addAttribute("i18nMessages", objectMapper.writeValueAsString(i18nMessages.messages))
        val unavailable = i18nMessages.error["unavailable"].takeIf { httpServletRequest.parameterMap.contains("unavailable") }
        // in the place of the login error: the pages a tenant already has show only that one
        val errors = unavailable?.let { i18nMessages.error + ("feedback" to it) } ?: i18nMessages.error
        model.addAttribute("errors", objectMapper.writeValueAsString(errors))
        model.addAttribute("hasServerSideErrors", unavailable != null || hasBadLoginFrom(httpServletRequest))
    }


    companion object {

        fun hasBadLoginFrom(httpServletRequest: HttpServletRequest) =
            httpServletRequest.session.getAttribute("SPRING_SECURITY_LAST_EXCEPTION") != null &&
                httpServletRequest.parameterMap.contains("error")

    }


}
