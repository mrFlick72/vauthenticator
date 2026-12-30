package com.vauthenticator.identity.role.domain

data class Role(val name: String, val description: String) {
    companion object {
        fun defaultRole() = Role("ROLE_USER", "ROLE_USER")
        fun adminRole() = Role("VAUTHENTICATOR_ADMIN", "VAUTHENTICATOR_ADMIN")
    }
}

class ProtectedRoleFromDeletionException(message: String) : RuntimeException(message)
