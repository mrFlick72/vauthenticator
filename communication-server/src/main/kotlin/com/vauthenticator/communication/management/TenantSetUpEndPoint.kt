package com.vauthenticator.communication.management

import com.vauthenticator.communication.domain.template.SetUpDefaultTemplates
import org.springframework.boot.actuate.endpoint.annotation.Endpoint
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation
import org.springframework.http.ResponseEntity

/**
 * This server's part of the Tenant Setup. Run it before the authorization server's: that setup creates the first
 * accounts, whose welcome emails need the templates in place. It is for operators only, on the management port.
 */
@Endpoint(id = "tenant-setup")
class TenantSetUpEndPoint(private val setUpDefaultTemplates: SetUpDefaultTemplates) {

    @WriteOperation
    fun tenantInit(): ResponseEntity<Unit> {
        setUpDefaultTemplates.execute()
        return ResponseEntity.noContent().build()
    }
}
