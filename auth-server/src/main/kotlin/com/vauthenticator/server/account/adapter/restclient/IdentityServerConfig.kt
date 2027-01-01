package com.vauthenticator.server.account.adapter.restclient

import com.vauthenticator.server.account.adapter.ForgettingAccountFlows
import com.vauthenticator.server.account.adapter.ForgettingPasswordChecker
import com.vauthenticator.server.account.adapter.RequestScopedAccountHolders
import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.keys.domain.KeyRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.HttpRedirects
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings
import org.springframework.web.client.RestClient
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.time.Clock
import java.time.Duration

/** The three ports about accounts, answered by the identity server. Nothing is asked until the first request needs it. */
@Configuration(proxyBeanMethods = false)
class IdentityServerConfig {

    @Bean
    fun internalTokenFactory(
        keyRepository: KeyRepository,
        jwtEncoder: JwtEncoder,
        authorizationServerSettings: AuthorizationServerSettings,
        clock: Clock
    ) = InternalTokenFactory(keyRepository, jwtEncoder, authorizationServerSettings.issuer.orEmpty(), clock)

    @Bean
    fun identityServerClient(
        restClientBuilder: RestClient.Builder,
        internalTokenFactory: InternalTokenFactory,
        objectMapper: ObjectMapper,
        @Value("\${identity-server.base-url:}") baseUrl: String,
        @Value("\${identity-server.connect-timeout:2s}") connectTimeout: Duration,
        // on the identity server, checking a password and publishing an event can take longer than 5s: a signup or a
        // reset waits up to its messaging.publish-timeout (10s)
        @Value("\${identity-server.read-timeout:15s}") readTimeout: Duration,
        // half of Tomcat's 200 threads: the others go on with what asks nothing about accounts
        @Value("\${identity-server.max-concurrent-calls:100}") maxConcurrentCalls: Int,
        // the rest of them is for the account lookups
        @Value("\${identity-server.max-concurrent-slow-calls:30}") maxConcurrentSlowCalls: Int
    ) = IdentityServerClient(
        identityServerRestClient(restClientBuilder, baseUrl, connectTimeout, readTimeout),
        internalTokenFactory,
        objectMapper,
        maxConcurrentCalls,
        maxConcurrentSlowCalls
    )

    @Bean
    fun accountHolders(identityServerClient: IdentityServerClient) =
        RequestScopedAccountHolders(RestClientAccountHolders(identityServerClient))

    @Bean
    fun passwordChecker(
        identityServerClient: IdentityServerClient,
        accountHolders: RequestScopedAccountHolders
    ): PasswordChecker = ForgettingPasswordChecker(RestClientPasswordChecker(identityServerClient), accountHolders)

    @Bean
    fun accountFlows(
        identityServerClient: IdentityServerClient,
        accountHolders: RequestScopedAccountHolders
    ): AccountFlows = ForgettingAccountFlows(RestClientAccountFlows(identityServerClient), accountHolders)
}

/**
 * The JDK client keeps and reuses connections. It sends a POST again only when the connection could not be opened, so
 * never one the identity server may have seen; a redirect is not followed, because it would send the POST again.
 */
fun identityServerRestClient(
    builder: RestClient.Builder, baseUrl: String, connectTimeout: Duration, readTimeout: Duration
): RestClient {
    check(baseUrl.isNotBlank()) {
        "identity-server.base-url is missing: set the address of the identity server, which answers about accounts"
    }
    check(runCatching { URI(baseUrl) }.getOrNull()?.let { it.scheme in listOf("http", "https") && it.host != null } == true) {
        "identity-server.base-url is not an http or https address"
    }
    check(connectTimeout.isPositive && readTimeout.isPositive) {
        "identity-server.connect-timeout and identity-server.read-timeout must be more than zero"
    }
    val requestFactory = ClientHttpRequestFactoryBuilder.jdk()
        .withHttpClientCustomizer { it.version(HttpClient.Version.HTTP_1_1) }
        .build(HttpClientSettings.defaults().withTimeouts(connectTimeout, readTimeout).withRedirects(HttpRedirects.DONT_FOLLOW))
    return builder.baseUrl(baseUrl.trimEnd('/')).requestFactory(requestFactory).build()
}
