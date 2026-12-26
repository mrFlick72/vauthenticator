package com.vauthenticator.server.config

import org.springframework.http.HttpMethod
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.security.web.util.matcher.OrRequestMatcher
import org.springframework.security.web.util.matcher.RequestMatcher

/**
 * The requests the authorization server security chain handles: its endpoints, plus the CORS preflight of the
 * userinfo and token endpoints. Spring Authorization Server matches userinfo for GET and POST only and token for POST
 * only, so without them a browser's OPTIONS reaches no chain that applies CORS and is answered without any
 * Access-Control-Allow-* header. That blocks, from another origin, a bearer call to userinfo and a token request
 * with a header of its own, such as the traceparent of a traced call.
 */
fun authorizationServerRequestMatcher(
    endpointsMatcher: RequestMatcher,
    userInfoEndpoint: String,
    tokenEndpoint: String
): RequestMatcher =
    OrRequestMatcher(
        endpointsMatcher,
        PathPatternRequestMatcher.pathPattern(HttpMethod.OPTIONS, userInfoEndpoint),
        PathPatternRequestMatcher.pathPattern(HttpMethod.OPTIONS, tokenEndpoint)
    )
