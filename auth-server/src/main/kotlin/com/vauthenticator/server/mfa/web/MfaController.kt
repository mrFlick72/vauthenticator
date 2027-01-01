package com.vauthenticator.server.mfa.web

import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.i18n.I18nMessageInjector
import com.vauthenticator.server.i18n.I18nScope
import com.vauthenticator.server.login.workflow.LoginWorkflowEngine
import com.vauthenticator.server.mfa.domain.*
import com.vauthenticator.server.page.domain.Page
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
import java.util.*

@Controller
class MfaController(
    private val i18nMessageInjector: I18nMessageInjector,
    private val publisher: ApplicationEventPublisher,
    private val loginWorkflowEngine: LoginWorkflowEngine,
    private val mfaLoginWorkflowHandler: MfaLoginWorkflowHandler,
    private val mfaFailureHandler: AuthenticationFailureHandler,
    private val issueMfaChallenge: IssueMfaChallenge,
    private val mfaVerifier: MfaVerifier
) {
    private val logger = LoggerFactory.getLogger(MfaController::class.java)

    @GetMapping("/mfa-challenge/send")
    fun view(authentication: Authentication): String {
        issueMfaChallenge.issueFor(authentication.name)

        return "redirect:/mfa-challenge"
    }

    @GetMapping("/mfa-challenge")
    fun view(
        model: Model
    ): String {
        model.addAttribute("assetBundle", Page.MFA.bundle)
        i18nMessageInjector.setMessagedFor(I18nScope.MFA_PAGE, model)

        return "template"
    }

    @PostMapping("/mfa-challenge")
    fun processSecondFactor(
        @RequestParam("mfa-code") mfaCode: String,
        @RequestParam("mfa-device-id", required = false) mfaDeviceId: Optional<String>,
        authentication: Authentication,
        request: HttpServletRequest,
        response: HttpServletResponse
    ) {
        try {
            val userName = authentication.name
            val challenge = MfaChallenge(mfaCode)
            mfaDeviceId.ifPresentOrElse(
                {
                    mfaVerifier.verifyAssociatedMfaChallengeFor(
                        userName,
                        MfaDeviceId(it),
                        challenge
                    )
                },
                {
                    mfaVerifier.verifyAssociatedMfaChallengeFor(userName, challenge)
                }
            )

            publisher.publishEvent(MfaSuccessEvent(authentication))
            loginWorkflowEngine.stepPassed(mfaLoginWorkflowHandler, request, response, authentication)
        } catch (e: IdentityServerUnavailableException) {
            throw e
        } catch (e: RuntimeException) {
            logger.error(e.message, e)
            val mfaException = MfaException("Invalid mfa code")
            publisher.publishEvent(MfaFailureEvent(authentication, mfaException))
            mfaFailureHandler.onAuthenticationFailure(request, response, mfaException)
        }
    }

}

