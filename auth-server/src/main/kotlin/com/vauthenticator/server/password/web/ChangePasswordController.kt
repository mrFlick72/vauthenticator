package com.vauthenticator.server.password.web

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.i18n.I18nMessageInjector
import com.vauthenticator.server.i18n.I18nScope
import com.vauthenticator.server.login.workflow.LoginWorkflowEngine
import com.vauthenticator.server.page.domain.Page
import com.vauthenticator.server.password.domain.changepassword.*
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.AuthenticationFailureHandler
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam

@Controller
class ChangePasswordController(
    private val i18nMessageInjector: I18nMessageInjector,
    private val accountFlows: AccountFlows,
    private val publisher: ApplicationEventPublisher,
    private val loginWorkflowEngine: LoginWorkflowEngine,
    private val changePasswordLoginWorkflowHandler: ChangePasswordLoginWorkflowHandler,
    private val changePasswordFailureHandler: AuthenticationFailureHandler
) {

    private val logger = LoggerFactory.getLogger(ChangePasswordController::class.java)

    @GetMapping("/change-password")
    fun view(model: Model): String {
        i18nMessageInjector.setMessagedFor(I18nScope.CHANGE_PASSWORD_PAGE, model)
        model.addAttribute("assetBundle", Page.CHANGE_PASSWORD.bundle)
        return "template"
    }

    @PostMapping("/change-password")
    fun resetPassword(
        @RequestParam("new-password") newPassword: String,
        authentication: Authentication,
        request: HttpServletRequest,
        response: HttpServletResponse
    ) {
        try {
            changePasswordFor(authentication, newPassword)
            loginWorkflowEngine.stepPassed(changePasswordLoginWorkflowHandler, request, response, authentication)
        } catch (e: IdentityServerUnavailableException) {
            throw e
        } catch (e: Exception) {
            logger.error(e.message, e)
            val changePasswordException = ChangePasswordException(e.message ?: "")
            publisher.publishEvent(ChangePasswordFailureEvent(authentication, changePasswordException))
            changePasswordFailureHandler.onAuthenticationFailure(request, response, changePasswordException)
        }

    }

    private fun changePasswordFor(authentication: Authentication, newPassword: String) {
        accountFlows.completeMandatoryPasswordChange(authentication.name, newPassword)
        publisher.publishEvent(ChangePasswordSuccessEvent(authentication))
    }
}
