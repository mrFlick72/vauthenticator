package com.vauthenticator.identity.role.api

import com.vauthenticator.identity.config.ApiPermissions
import com.vauthenticator.identity.role.domain.Group
import com.vauthenticator.identity.role.domain.GroupRepository
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*

private const val READ_GROUP = "admin:group-reader"
private const val SAVE_GROUP = "admin:group-writer"
private const val DELETE_GROUP = "admin:group-eraser"

@RestController
class GroupEndPoint(
    private val groupRepository: GroupRepository,
    private val permissions: ApiPermissions
) {

    @GetMapping("/api/groups")
    fun findAllGroups(authentication: Authentication?): ResponseEntity<List<Group>> {
        permissions.validate(authentication, READ_GROUP)
        val groups = groupRepository.findAll()
        return ResponseEntity.ok().body(groups)
    }

    @PutMapping("/api/groups")
    fun saveGroup(authentication: Authentication?, @RequestBody group: Group): ResponseEntity<Unit> {
        permissions.validate(authentication, SAVE_GROUP)
        groupRepository.save(group)
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/api/groups/{groupId}")
    fun deleteGroup(authentication: Authentication?, @PathVariable groupId: String): ResponseEntity<Unit> {
        permissions.validate(authentication, DELETE_GROUP)
        groupRepository.delete(groupId)
        return ResponseEntity.noContent().build()
    }

    @PutMapping("/api/groups/{groupId}/roles")
    fun associateRoleToAGroup(
        authentication: Authentication?,
        @PathVariable groupId: String, @RequestBody representation: RoleToGroupAssociationRepresentation
    ): ResponseEntity<Unit> {
        permissions.validate(authentication, SAVE_GROUP)
        return if (representation.haveNoCommonElements()) {
            groupRepository.roleAssociation(groupId, *representation.toBeAssociated.toTypedArray())
            groupRepository.roleDeAssociation(groupId, *representation.toBeDeAssociated.toTypedArray())
            ResponseEntity.noContent().build()
        } else {
            ResponseEntity.badRequest().build()
        }
    }

}

data class RoleToGroupAssociationRepresentation(
    val toBeAssociated: List<String>, val toBeDeAssociated: List<String>
) {
    fun haveNoCommonElements(): Boolean {
        return toBeAssociated.intersect(toBeDeAssociated.toSet()).isEmpty()
    }
}
