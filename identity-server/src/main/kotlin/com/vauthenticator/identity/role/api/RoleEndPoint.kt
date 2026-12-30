package com.vauthenticator.identity.role.api

import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.role.domain.ProtectedRoleFromDeletionException
import com.vauthenticator.identity.role.domain.Role
import com.vauthenticator.identity.role.domain.RoleRepository
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.noContent
import org.springframework.http.ResponseEntity.ok
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*

private const val READ_ROLE = "admin:role-reader"
private const val SAVE_ROLE = "admin:role-writer"
private const val DELETE_ROLE = "admin:role-eraser"

@RestController
class RoleEndPoint(
    private val roleRepository: RoleRepository,
    private val permissions: ApiPermissions
) {

    @GetMapping("/api/roles")
    fun findAllRole(authentication: Authentication?) = run {
        permissions.validate(authentication, READ_ROLE)
        ok().body(roleRepository.findAll())
    }

    @PutMapping("/api/roles")
    fun saveRole(authentication: Authentication?, @RequestBody role: Role) = run {
        permissions.validate(authentication, SAVE_ROLE)
        roleRepository.save(role)
        noContent().build<Unit>()
    }

    @DeleteMapping("/api/roles/{roleId}")
    fun deleteRole(authentication: Authentication?, @PathVariable roleId: String) = run {
        permissions.validate(authentication, DELETE_ROLE)
        roleRepository.delete(roleId)
        noContent().build<Unit>()
    }

    @ExceptionHandler(ProtectedRoleFromDeletionException::class)
    fun defaultRoleDeleteExceptionHandler() =
        ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).build<Unit>()
}
