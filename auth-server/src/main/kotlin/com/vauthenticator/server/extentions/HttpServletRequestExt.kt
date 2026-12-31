package com.vauthenticator.server.extentions

import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import jakarta.servlet.http.HttpServletRequest

fun HttpServletRequest.oauth2ClientId(): ClientAppId? =
    getParameter("client_id")?.let(::ClientAppId)

/** The client app this request is for (`client_id` parameter, then the saved authorization request), if any. */
fun HttpServletRequest.requestedClientAppId(): ClientAppId? =
    oauth2ClientId() ?: getSession(false)?.oauth2ClientId()
