package com.vauthenticator.server.config

import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.proc.SecurityContext
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.IdentityServerUnavailableException
import com.vauthenticator.server.keys.adapter.spring.KeysJWKSource
import com.vauthenticator.server.keys.domain.KeyDecrypter
import com.vauthenticator.server.keys.domain.KeyRepository
import com.vauthenticator.server.keys.domain.Kid
import com.vauthenticator.server.lambdas.AwsLambdaFunctionContextFactory
import com.vauthenticator.server.lambdas.LambdaFunction
import com.vauthenticator.server.lambdas.LambdaTokenEnhancer
import com.vauthenticator.server.oauth2.clientapp.domain.ClientApplicationRepository
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.AVAILABLE_SCOPES
import com.vauthenticator.server.oauth2.clientapp.domain.Scope.Companion.OPEN_ID
import com.vauthenticator.server.oauth2.clientapp.domain.StoreClientApplication
import com.vauthenticator.server.oauth2.registeredclient.ClientAppRegisteredClientRepository
import com.vauthenticator.server.oauth2.token.InternalScopeGuard
import com.vauthenticator.server.oauth2.token.InternalTokenRefusingJwtDecoder
import com.vauthenticator.server.oauth2.token.OAuth2TokenEnhancer
import com.vauthenticator.server.oidc.logout.ClearSessionStateLogoutHandler
import com.vauthenticator.server.oidc.sessionmanagement.SessionManagementFactory
import com.vauthenticator.server.oidc.sessionmanagement.sendAuthorizationResponse
import com.vauthenticator.server.oidc.token.IdTokenEnhancer
import com.vauthenticator.server.oidc.userinfo.UserInfoEnhancer
import com.vauthenticator.server.oidc.userinfo.UserInfoFailureHandler
import com.vauthenticator.server.oidc.userinfo.UserInfoUnavailableException
import com.vauthenticator.server.role.adapter.token.GroupTokenEnhancer
import com.vauthenticator.server.role.adapter.token.RoleTokenEnhancer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository
import org.springframework.security.oauth2.server.authorization.oidc.web.authentication.OidcLogoutAuthenticationSuccessHandler
import org.springframework.security.web.authentication.preauth.AbstractPreAuthenticatedProcessingFilter
import com.vauthenticator.server.login.workflow.LoginWorkflowEngine
import com.vauthenticator.server.login.workflow.LoginWorkflowFilter
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.security.authentication.AuthenticationTrustResolver
import org.springframework.security.web.RedirectStrategy
import org.springframework.security.web.savedrequest.RequestCache
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer
import org.springframework.security.web.DefaultRedirectStrategy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher
import org.springframework.web.cors.CorsConfigurationSource
import javax.sql.DataSource


@Configuration(proxyBeanMethods = false)
class AuthorizationServerConfig {

    @Value("\${auth.oidcIss:}")
    lateinit var oidcIss: String

    @Autowired
    lateinit var corsConfigurationSource: CorsConfigurationSource

    @Bean
    fun jwkSource(keyRepository: KeyRepository, keyDecrypter: KeyDecrypter): JWKSource<SecurityContext?> =
        KeysJWKSource(keyDecrypter, keyRepository)

    @Bean
    fun nimbusJwsEncoder(jwkSource: JWKSource<SecurityContext>): JwtEncoder {
        return NimbusJwtEncoder(jwkSource)
    }

    @Bean
    fun jwtDecoder(jwkSource: JWKSource<SecurityContext?>?): JwtDecoder {
        return InternalTokenRefusingJwtDecoder(OAuth2AuthorizationServerConfiguration.jwtDecoder(jwkSource))
    }

    @Bean
    fun jwtCustomizer(
        keyRepository: KeyRepository,
        lambdaFunction: LambdaFunction,
        clientApplicationRepository: ClientApplicationRepository,
        accountHolders: AccountHolders,
        @Value("\${vauthenticator.token.role-claim-name:authorities}") roleClaimName: String,
        @Value("\${vauthenticator.token.group-claim-name:groups}") groupClaimName: String,
        @Value("\${vauthenticator.lambda.aws.enabled:false}") enabled: Boolean,
        @Value("\${vauthenticator.lambda.aws.function-name:vauthenticator-token-enhancer}") lambdaName: String,

        ): OAuth2TokenCustomizer<JwtEncodingContext> {
        return OAuth2TokenCustomizer { context: JwtEncodingContext ->
            val assignedKeys = mutableSetOf<Kid>()
            RoleTokenEnhancer("id_token", roleClaimName).customize(context)
            RoleTokenEnhancer(OAuth2TokenType.ACCESS_TOKEN.value, roleClaimName).customize(context)

            GroupTokenEnhancer("id_token", groupClaimName, accountHolders).customize(context)
            GroupTokenEnhancer(OAuth2TokenType.ACCESS_TOKEN.value, groupClaimName, accountHolders).customize(context)

            OAuth2TokenEnhancer(assignedKeys, keyRepository, clientApplicationRepository).customize(context)
            IdTokenEnhancer(assignedKeys, keyRepository).customize(context)
            LambdaTokenEnhancer(enabled, lambdaName, lambdaFunction, AwsLambdaFunctionContextFactory(accountHolders))
                .customize(context)

            // last: it reads the claims all the others leave
            InternalScopeGuard().customize(context)
        }
    }

    @Bean
    fun registeredClientRepository(
        storeClientApplication: StoreClientApplication,
        clientRepository: ClientApplicationRepository
    ): RegisteredClientRepository {
        return ClientAppRegisteredClientRepository(storeClientApplication, clientRepository)
    }

    // Spring Authorization Server takes only JdbcOperations, not JdbcClient: the one place that builds one (#488)
    @Bean("oAuth2AuthorizationService")
    fun jdbcOAuth2AuthorizationService(
        dataSource: DataSource,
        registeredClientRepository: RegisteredClientRepository
    ): OAuth2AuthorizationService {
        return JdbcOAuth2AuthorizationService(JdbcTemplate(dataSource), registeredClientRepository)
    }

    @Bean
    fun providerSettings(): AuthorizationServerSettings =
        AuthorizationServerSettings.builder().issuer(oidcIss).build()


    @Bean
    fun loginWorkflowFilter(
        loginWorkflowEngine: LoginWorkflowEngine,
        providerSettings: AuthorizationServerSettings,
        authenticationTrustResolver: AuthenticationTrustResolver,
        loginWorkflowRequestCache: RequestCache,
        loginWorkflowRedirectStrategy: RedirectStrategy
    ) = LoginWorkflowFilter(
        loginWorkflowEngine,
        PathPatternRequestMatcher.withDefaults().matcher(providerSettings.authorizationEndpoint),
        authenticationTrustResolver,
        loginWorkflowRequestCache,
        loginWorkflowRedirectStrategy
    )

    // the login workflow filter runs only inside the authorization server security chain: keep Spring Boot
    // from also registering it as a servlet filter on every request
    @Bean
    fun loginWorkflowFilterRegistration(loginWorkflowFilter: LoginWorkflowFilter) =
        FilterRegistrationBean(loginWorkflowFilter).apply { isEnabled = false }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun authorizationServerSecurityFilterChain(
        providerSettings: AuthorizationServerSettings,
        redisTemplate: RedisTemplate<String, String?>,
        loginWorkflowFilter: LoginWorkflowFilter,
        accountHolders: AccountHolders,
        http: HttpSecurity
    ): SecurityFilterChain {
        http.csrf { it.disable() }.headers { it.frameOptions { it.disable() } }
        http.cors { it.configurationSource(corsConfigurationSource) }

        val userInfoEnhancer = UserInfoEnhancer(accountHolders)
        val clearSessionStateLogoutHandler = ClearSessionStateLogoutHandler(redisTemplate)
        val oidcLogoutAuthenticationSuccessHandler = OidcLogoutAuthenticationSuccessHandler()

        val authorizationServerConfigurer = OAuth2AuthorizationServerConfigurer()
        http
            .securityMatcher(
                authorizationServerRequestMatcher(
                    authorizationServerConfigurer.endpointsMatcher,
                    providerSettings.oidcUserInfoEndpoint,
                    providerSettings.tokenEndpoint
                )
            )
            .with(
                authorizationServerConfigurer, { it.oidc(Customizer.withDefaults()) }// Enable OpenID Connect 1.0
            )
            .authorizeHttpRequests { it.anyRequest().authenticated() }
            // Redirect to the login page when not authenticated from the
            // authorization endpoint
            .exceptionHandling {
                it.defaultAuthenticationEntryPointFor(
                    LoginUrlAuthenticationEntryPoint("/login"),
                    MediaTypeRequestMatcher(MediaType.TEXT_HTML)
                )
            }

        authorizationServerConfigurer.oidc { configurer ->
            configurer.userInfoEndpoint { customizer ->
                customizer.userInfoMapper { context ->
                    try {
                        userInfoEnhancer.oidcUserInfoFrom(context)
                    } catch (e: IdentityServerUnavailableException) {
                        throw UserInfoUnavailableException(e)
                    }
                }.errorResponseHandler(UserInfoFailureHandler())
            }.providerConfigurationEndpoint { customizer ->
                customizer.providerConfigurationCustomizer { providerConfiguration ->
                    AVAILABLE_SCOPES
                        .filter { it != OPEN_ID }
                        .forEach { providerConfiguration.scope(it.content) }
                }
            }.logoutEndpoint { customizer ->
                customizer.logoutResponseHandler { request, response, authentication ->
                    clearSessionStateLogoutHandler.logout(request, response, authentication)
                    oidcLogoutAuthenticationSuccessHandler.onAuthenticationSuccess(request, response, authentication)
                }
            }
        }
            .authorizationEndpoint {
                it.authorizationResponseHandler(
                    sendAuthorizationResponse(
                        redisTemplate,
                        SessionManagementFactory(providerSettings),
                        DefaultRedirectStrategy()
                    )
                )
            }
        // must run before the authorization endpoint filter, which the configurer also registers before
        // AbstractPreAuthenticatedProcessingFilter, but later, when the chain is built
        http.addFilterBefore(loginWorkflowFilter, AbstractPreAuthenticatedProcessingFilter::class.java)
        http.exceptionHandling { it.authenticationEntryPoint(LoginUrlAuthenticationEntryPoint("/login")) }
            .oauth2ResourceServer { it.jwt {} }

        return http.build()
    }

}
