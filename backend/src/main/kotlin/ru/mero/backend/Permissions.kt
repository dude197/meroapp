package ru.mero.backend

enum class AccessPermission {
    VIEW_ADMIN_EVENTS,
    MANAGE_EVENTS,
    DELETE_EVENTS,
    MANAGE_USERS,
    MANAGE_ROLES,
    MODERATE_REPORTS,
    MODERATE_EVENTS,
    MODERATE_MESSAGES,
}

fun UserDto.hasAccess(permission: AccessPermission): Boolean = when (role) {
    UserRole.user -> false
    UserRole.moderator -> permission in setOf(
        AccessPermission.VIEW_ADMIN_EVENTS,
        AccessPermission.MANAGE_EVENTS,
        AccessPermission.MODERATE_REPORTS,
        AccessPermission.MODERATE_EVENTS,
        AccessPermission.MODERATE_MESSAGES,
    )
    UserRole.admin -> permission != AccessPermission.MANAGE_ROLES
    UserRole.superAdmin -> true
}

fun UserDto.requireAccess(permission: AccessPermission): UserDto {
    if (!hasAccess(permission)) {
        val action = when (permission) {
            AccessPermission.VIEW_ADMIN_EVENTS -> "просматривать административный список событий"
            AccessPermission.MANAGE_EVENTS -> "создавать и редактировать события"
            AccessPermission.DELETE_EVENTS -> "удалять события"
            AccessPermission.MANAGE_USERS -> "управлять пользователями"
            AccessPermission.MANAGE_ROLES -> "назначать роли"
            AccessPermission.MODERATE_REPORTS -> "рассматривать жалобы"
            AccessPermission.MODERATE_EVENTS -> "модерировать события"
            AccessPermission.MODERATE_MESSAGES -> "модерировать сообщения"
        }
        forbidden("Роль $role не позволяет $action")
    }
    return this
}
