package com.vauthenticator.communication.adapter.welcome.restclient

import com.vauthenticator.communication.domain.welcome.AccountReader
import org.springframework.core.ParameterizedTypeReference
import org.springframework.web.client.RestClient

/**
 * Reads an account from `GET /api/admin/accounts/{email}/email` at the [restClient]'s address
 * (`communication.identity-server.base-url`), as the `vauthenticator-communication-server` client app of the
 * authorization server (the [restClient] adds its access token). That API answers an
 * unknown email with an empty body. Only the account holder's values it gives are kept, named as the events name
 * them: email, names, enabled and authorities, not the birth date, phone or locale an event carries.
 */
class RestClientAccountReader(private val restClient: RestClient) : AccountReader {

    override fun accountFor(email: String): Map<String, Any>? =
        restClient.get()
            .uri("/api/admin/accounts/{email}/email", email)
            .retrieve()
            .body(object : ParameterizedTypeReference<Map<String, Any?>>() {})
            ?.let { account ->
                ACCOUNT_VALUES.associateWith { account[it] }
                    .filterValues { it != null }
                    .mapValues { it.value!! } + ("username" to (account["email"] ?: email))
            }

    private companion object {
        val ACCOUNT_VALUES = listOf("email", "firstName", "lastName", "enabled", "authorities")
    }
}
