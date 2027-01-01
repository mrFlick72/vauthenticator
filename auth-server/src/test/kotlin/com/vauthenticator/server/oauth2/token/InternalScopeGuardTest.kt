package com.vauthenticator.server.oauth2.token

import com.vauthenticator.server.VAuthenticatorApplication
import com.vauthenticator.server.lambdas.LambdaFunction
import com.vauthenticator.server.lambdas.LambdaFunctionContent
import com.vauthenticator.server.lambdas.LambdaFunctionContext
import com.vauthenticator.server.lambdas.LambdaFunctionDependencies
import com.vauthenticator.server.lambdas.LambdaFunctionId
import com.vauthenticator.server.lambdas.LambdaFunctionName
import com.vauthenticator.server.management.init.KeySetUpJob
import com.vauthenticator.server.oauth2.clientapp.domain.*
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import com.vauthenticator.server.support.ClientAppFixture.aClientApp
import com.vauthenticator.server.support.EMAIL
import com.vauthenticator.server.support.JdbcUtils
import com.vauthenticator.server.support.StubIdentityServer
import jakarta.servlet.Filter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.support.GenericApplicationContext
import org.springframework.http.MediaType.TEXT_HTML
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.util.UriComponentsBuilder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.util.*
import java.util.function.Supplier

private const val PASSWORD = "the-account-password"
private const val CLIENT_ID = "a-client-app"
private const val CLIENT_SECRET = "a-client-secret"
private const val CALLBACK = "http://a-client-app/callback"
private const val INTERNAL_SCOPE = "internal:identity"

/** No issued token carries the internal scope, on the whole server: whatever puts it there, for every grant and token. */
class InternalScopeGuardTest {

    companion object {
        private lateinit var server: ConfigurableApplicationContext
        private lateinit var mvc: MockMvc
        private val lambda = ALambda()
        private val identityServer = StubIdentityServer()

        @JvmStatic
        @BeforeAll
        fun startServer() {
            System.setProperty("aws.region", "eu-central-1")
            JdbcUtils.resetDb()
            server = SpringApplicationBuilder(VAuthenticatorApplication::class.java)
                .initializers(ApplicationContextInitializer<GenericApplicationContext> { context ->
                    context.registerBean(
                        "aLambda", LambdaFunction::class.java, Supplier { lambda }, { it.isPrimary = true }
                    )
                })
                .run(
                    "--spring.config.additional-location=file:local/application.yml",
                    "--server.port=0",
                    "--management.server.port=0",
                    "--spring.kafka.bootstrap-servers=127.0.0.1:1",
                    "--vauthenticator.lambda.aws.enabled=true",
                    "--identity-server.base-url=${identityServer.baseUrl}"
                )
            mvc = MockMvcBuilders.webAppContextSetup(server as WebApplicationContext)
                .addFilters<DefaultMockMvcBuilder>(
                    server.getBean("identityServerUnavailableFilter", FilterRegistrationBean::class.java).filter as Filter
                )
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()

            val encoder = server.getBean(VAuthenticatorPasswordEncoder::class.java)
            server.getBean(KeySetUpJob::class.java).execute()
            identityServer.has(anAccountHolder(), PASSWORD)
            server.getBean(ClientApplicationRepository::class.java).save(
                aClientApp(ClientAppId(CLIENT_ID), password = Secret(encoder.encode(CLIENT_SECRET))).copy(
                    withPkce = WithPkce.disabled,
                    authorizedGrantTypes = AuthorizedGrantTypes(AuthorizedGrantType.entries),
                    webServerRedirectUri = CallbackUri(CALLBACK),
                    accessTokenValidity = TokenTimeToLive(600),
                    refreshTokenValidity = TokenTimeToLive(600)
                )
            )
            // no use case saves it: the row is written straight to the database
            JdbcUtils.jdbcClient
                .sql("UPDATE CLIENT_APPLICATION SET scopes = :scopes WHERE client_app_id = :id")
                .param("scopes", "openid,profile,$INTERNAL_SCOPE").param("id", CLIENT_ID)
                .update()
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            server.close()
            identityServer.close()
        }
    }

    private val session = MockHttpSession()
    private val json = ObjectMapper()

    @BeforeEach
    fun setUp() = lambda.addsNothing()

    @Test
    fun `a stored client app with the internal scope gets no token with it, and the others as before`() {
        assertRefused(clientCredentials("scope" to INTERNAL_SCOPE))
        assertRefused(clientCredentials("scope" to "profile $INTERNAL_SCOPE"))

        assertThat(scopeOf(clientCredentials("scope" to "profile"), "access_token")).isEqualTo(listOf("profile"))
        assertThat(scopeOf(clientCredentials(), "access_token")).isNull()
    }

    @Test
    fun `an account holder's tokens do not have it either, also after a refresh`() {
        assertRefused(authorizationCode("openid $INTERNAL_SCOPE"))

        val tokens = authorizationCode("openid profile")
        assertThat(scopeOf(tokens, "access_token") as List<*>).containsExactlyInAnyOrder("openid", "profile")
        assertThat(scopeOf(tokens, "id_token")).isNull()

        // an authorization that was given the scope before it was reserved
        JdbcUtils.jdbcClient.sql("UPDATE oauth2_authorization SET authorized_scopes = :scopes")
            .param("scopes", "openid,profile,$INTERNAL_SCOPE").update()
        assertRefused(refresh(tokens))
        assertRefused(refresh(tokens, "scope" to INTERNAL_SCOPE))
        assertThat(scopeOf(refresh(tokens, "scope" to "openid"), "access_token")).isEqualTo(listOf("openid"))
    }

    @Test
    fun `the claims of the lambda cannot add it to a token, whatever their form`() {
        val forms = listOf(
            INTERNAL_SCOPE, "openid $INTERNAL_SCOPE", listOf(INTERNAL_SCOPE), listOf("openid", INTERNAL_SCOPE),
            setOf("openid", INTERNAL_SCOPE), arrayOf(INTERNAL_SCOPE), listOf("openid $INTERNAL_SCOPE")
        )
        val tokens = authorizationCode("openid profile")

        forms.forEach { scope ->
            lambda.adds("access_token_claims", scope)
            assertRefused(clientCredentials("scope" to "profile"))
            assertRefused(refresh(tokens))

            lambda.adds("id_token_claims", scope)
            assertRefused(refresh(tokens))
        }
        listOf("access_token_claims", "id_token_claims").forEach {
            lambda.adds(it, INTERNAL_SCOPE)
            assertRefused(authorizationCode("openid profile"))
        }
    }

    @Test
    fun `a scope of the lambda that only resembles it is left alone`() {
        val scopes = listOf("internal:identity-reader", "an-internal:identity")
        lambda.adds("access_token_claims", scopes)

        assertThat(scopeOf(clientCredentials("scope" to "profile"), "access_token")).isEqualTo(scopes)
    }

    @Test
    fun `client credentials ask nothing about accounts, also for the lambda`() {
        identityServer.asked.clear()

        clientCredentials("scope" to "profile")

        assertThat(identityServer.asked).isEmpty()
    }

    @Test
    fun `without an identity server an account holder gets no token, and the lambda nothing to add`() {
        val tokens = authorizationCode("openid profile")
        identityServer.asked.clear()
        lambda.runs = 0

        val answer = identityServer.whileAnswering(503) {
            mvc.perform(
                post("/oauth2/token").with(httpBasic(CLIENT_ID, CLIENT_SECRET))
                    .param("grant_type", "refresh_token").param("refresh_token", tokens["refresh_token"].asString())
            ).andReturn().response
        }

        assertThat(answer.status).isEqualTo(503)
        assertThat(answer.contentAsString).contains("temporarily_unavailable").doesNotContain("token")
        assertThat(identityServer.asked.map { it.operation }).containsExactly("account-lookup")
        assertThat(lambda.runs).isZero()
        assertThat(refresh(tokens).has("access_token")).isTrue()
    }

    private fun assertRefused(response: JsonNode) {
        assertThat(response["error"]?.asString()).isEqualTo("invalid_scope")
        assertThat(response.has("access_token")).isFalse()
        assertThat(response.has("id_token")).isFalse()
    }

    private fun scopeOf(response: JsonNode, token: String): Any? {
        assertThat(response.has(token)).describedAs("$token in $response").isTrue()
        val claims = Base64.getUrlDecoder().decode(response[token].asString().split(".")[1])
        return json.readValue(claims, Map::class.java)["scope"]
    }

    private fun clientCredentials(vararg form: Pair<String, String>) =
        tokenRequest("grant_type" to "client_credentials", *form)

    private fun refresh(tokens: JsonNode, vararg form: Pair<String, String>) = tokenRequest(
        "grant_type" to "refresh_token", "refresh_token" to tokens["refresh_token"].asString(), *form
    )

    private fun authorizationCode(scope: String): JsonNode {
        mvc.perform(post("/login").session(session).with(csrf()).param("username", EMAIL).param("password", PASSWORD))
        val callback = mvc.perform(
            get("/oauth2/authorize").session(session).accept(TEXT_HTML)
                .queryParam("response_type", "code").queryParam("scope", scope)
                .queryParam("client_id", CLIENT_ID).queryParam("redirect_uri", CALLBACK)
        ).andReturn().response.redirectedUrl!!
        val code = UriComponentsBuilder.fromUriString(callback).build().queryParams.getFirst("code")!!
        return tokenRequest("grant_type" to "authorization_code", "code" to code, "redirect_uri" to CALLBACK)
    }

    private fun tokenRequest(vararg form: Pair<String, String>): JsonNode {
        val request = post("/oauth2/token").with(httpBasic(CLIENT_ID, CLIENT_SECRET))
        form.forEach { (name, value) -> request.param(name, value) }
        val response = mvc.perform(request).andReturn().response
        return json.readTree(response.contentAsString).also {
            assertThat(response.status).isEqualTo(if (it.has("error")) 400 else 200)
        }
    }

    private class ALambda : LambdaFunction {
        private var claims: Map<String, Any> = emptyMap()
        var runs = 0

        fun addsNothing() {
            claims = emptyMap()
        }

        fun adds(tokenClaims: String, scope: Any) {
            claims = mapOf(tokenClaims to mapOf("scope" to scope))
        }

        override fun execute(id: LambdaFunctionId, context: LambdaFunctionContext) =
            LambdaFunctionContext(context.content + claims).also { runs++ }

        override fun save(
            name: LambdaFunctionName, content: LambdaFunctionContent, dependencies: LambdaFunctionDependencies
        ) = LambdaFunctionId(name.content)

        override fun delete(id: LambdaFunctionId) = Unit
    }
}
