package com.vauthenticator.identity.management

import com.vauthenticator.identity.account.domain.CreateFirstAdministrator
import org.springframework.boot.actuate.endpoint.annotation.Endpoint
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation
import org.springframework.http.ResponseEntity

/**
 * This server's part of the Tenant Setup: run it after the communication server's and before the authorization
 * server's. It is for operators only, on the management port.
 */
@Endpoint(id = "tenant-setup")
class TenantSetUpEndPoint(private val createFirstAdministrator: CreateFirstAdministrator) {

    @WriteOperation
    fun tenantInit(): ResponseEntity<Unit> {
        createFirstAdministrator.execute()
        return ResponseEntity.noContent().build()
    }
}
