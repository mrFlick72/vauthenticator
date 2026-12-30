package com.vauthenticator.communication.api

import com.vauthenticator.communication.domain.template.EMailTemplate
import com.vauthenticator.communication.domain.template.EMailType
import com.vauthenticator.communication.domain.template.SmsTemplate
import com.vauthenticator.communication.domain.template.SmsType
import com.vauthenticator.communication.domain.template.TemplateNotSetUpException
import com.vauthenticator.communication.domain.template.TemplateRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class TemplateEndPointsTest {

    private val templateRepository = mockk<TemplateRepository>()
    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
            EMailTemplateEndPoint(templateRepository, ApiPermissions()),
            SmsTemplateEndPoint(templateRepository, ApiPermissions())
        ).setControllerAdvice(TemplateApiExceptionAdvice()).build()
    }

    private fun jwt(scopes: List<String> = emptyList(), authorities: List<String> = emptyList()) =
        JwtAuthenticationToken(
            Jwt.withTokenValue("a-token").header("alg", "none")
                .claim("scope", scopes)
                .claim("authorities", authorities)
                .build()
        )

    @Test
    fun `an email template is read with the reader scope`() {
        every { templateRepository.emailTemplateFor(EMailType.MFA) } returns EMailTemplate(EMailType.MFA, "A_TEMPLATE")

        mockMvc.perform(get("/api/email-template/MFA").principal(jwt(listOf(EMAIL_TEMPLATE_READER))))
            .andExpect(status().isOk)
            .andExpect(content().json("""{"emailType":"MFA","body":"A_TEMPLATE"}""", JsonCompareMode.STRICT))
    }

    @Test
    fun `an email template is saved with the writer scope`() {
        every { templateRepository.save(EMailTemplate(EMailType.MFA, "NEW")) } just runs

        mockMvc.perform(
            put("/api/email-template").principal(jwt(listOf(EMAIL_TEMPLATE_WRITER)))
                .contentType(MediaType.APPLICATION_JSON).content("""{"emailType":"MFA","body":"NEW"}""")
        ).andExpect(status().isNoContent)

        verify { templateRepository.save(EMailTemplate(EMailType.MFA, "NEW")) }
    }

    @Test
    fun `an sms template is read and saved with the sms scopes`() {
        every { templateRepository.smsTemplateFor(SmsType.MFA) } returns SmsTemplate(SmsType.MFA, "code {{ mfaCode }}")
        every { templateRepository.save(any<SmsTemplate>()) } just runs

        mockMvc.perform(get("/api/sms-template/MFA").principal(jwt(listOf(SMS_TEMPLATE_READER))))
            .andExpect(status().isOk)
            .andExpect(content().json("""{"smsType":"MFA","body":"code {{ mfaCode }}"}""", JsonCompareMode.STRICT))
        mockMvc.perform(
            put("/api/sms-template").principal(jwt(listOf(SMS_TEMPLATE_WRITER)))
                .contentType(MediaType.APPLICATION_JSON).content("""{"smsType":"MFA","body":"NEW"}""")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `a token without the scope is forbidden`() {
        mockMvc.perform(get("/api/email-template/MFA").principal(jwt(listOf(SMS_TEMPLATE_READER))))
            .andExpect(status().isForbidden)
        mockMvc.perform(
            put("/api/sms-template").principal(jwt(listOf(SMS_TEMPLATE_READER)))
                .contentType(MediaType.APPLICATION_JSON).content("""{"smsType":"MFA","body":"NEW"}""")
        ).andExpect(status().isForbidden)

        verify(exactly = 0) { templateRepository.save(any<SmsTemplate>()) }
    }

    @Test
    fun `an administrator needs no template scope`() {
        every { templateRepository.emailTemplateFor(EMailType.MFA) } returns EMailTemplate(EMailType.MFA, "A_TEMPLATE")

        mockMvc.perform(get("/api/email-template/MFA").principal(jwt(listOf("admin:full-access"))))
            .andExpect(status().isOk)
        mockMvc.perform(get("/api/email-template/MFA").principal(jwt(authorities = listOf("VAUTHENTICATOR_ADMIN"))))
            .andExpect(status().isOk)
    }

    @Test
    fun `a caller without a bearer JWT, even an administrator in a session, is unauthorized`() {
        val sessionAdmin = UsernamePasswordAuthenticationToken.authenticated(
            "admin@example.com", "", listOf(SimpleGrantedAuthority("VAUTHENTICATOR_ADMIN"))
        )

        mockMvc.perform(get("/api/email-template/MFA").principal(sessionAdmin)).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/email-template/MFA")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `a template that is not set up is not found`() {
        every { templateRepository.smsTemplateFor(SmsType.MFA) } throws TemplateNotSetUpException("not set up")

        mockMvc.perform(get("/api/sms-template/MFA").principal(jwt(listOf(SMS_TEMPLATE_READER))))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `a template without its type or body is refused`() {
        listOf("""{"body":"NEW"}""", """{"emailType":"MFA"}""", """{"emailType":"UNKNOWN","body":"NEW"}""").forEach {
            mockMvc.perform(
                put("/api/email-template").principal(jwt(listOf(EMAIL_TEMPLATE_WRITER)))
                    .contentType(MediaType.APPLICATION_JSON).content(it)
            ).andExpect(status().isBadRequest)
        }

        verify(exactly = 0) { templateRepository.save(any<EMailTemplate>()) }
    }
}
