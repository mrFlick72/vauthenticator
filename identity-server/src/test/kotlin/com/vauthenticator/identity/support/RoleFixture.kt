package com.vauthenticator.identity.support

import com.vauthenticator.identity.role.domain.Role


val defaultRole = Role("ROLE_USER", "Default User Role")
val adminRole = Role("ROLE_ADMIN", "Admin User Role")
val protectedRoleNames = listOf("ROLE_USER")
val roles = listOf<Role>(defaultRole, adminRole)
