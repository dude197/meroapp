package ru.mero.backend

import at.favre.lib.crypto.bcrypt.BCrypt
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.UUID

private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

class UserService(
    private val avatarService: AvatarService,
    private val reviewService: ReviewService,
) {
    suspend fun getById(id: UUID): UserDto = dbQuery {
        Users.selectAll().where { Users.id eq id }.singleOrNull()?.toUserDto()
            ?: notFound("Пользователь не найден")
    }

    suspend fun getAll(): List<UserDto> = dbQuery {
        Users.selectAll().orderBy(Users.createdAt to SortOrder.DESC).map { it.toUserDto() }
    }

    suspend fun updateRole(targetId: UUID, currentId: UUID, role: UserRole): UserDto {
        if (targetId == currentId) conflict("Нельзя изменить собственную роль")
        return dbQuery {
            Users.selectAll().where { Users.id eq targetId }.singleOrNull()
                ?: notFound("Пользователь не найден")
            Users.update({ Users.id eq targetId }) {
                it[Users.role] = role.name
                it[updatedAt] = Instant.now()
            }
            createNotification(
                userId = targetId,
                title = "Изменена роль",
                body = "Вам назначена роль: $role",
            )
            Users.selectAll().where { Users.id eq targetId }.single().toUserDto()
        }
    }

    suspend fun updateAccountStatus(current: UserDto, targetId: UUID, isBanned: Boolean): UserDto {
        if (current.id == targetId.toString()) conflict("Нельзя заблокировать собственный аккаунт")
        return dbQuery {
            val target = Users.selectAll().where { Users.id eq targetId }.singleOrNull()
                ?: notFound("Пользователь не найден")
            val targetRole = UserRole.entries.find { it.name == target[Users.role] } ?: UserRole.user
            if (current.role != UserRole.superAdmin &&
                (current.role != UserRole.admin || targetRole !in setOf(UserRole.user, UserRole.moderator))
            ) {
                forbidden("Недостаточно прав для блокировки этого аккаунта")
            }
            Users.update({ Users.id eq targetId }) {
                it[Users.isBanned] = isBanned
                it[updatedAt] = Instant.now()
            }
            if (isBanned) {
                AuthSessions.update({ AuthSessions.userId eq targetId }) { it[revokedAt] = Instant.now() }
            }
            createNotification(
                targetId,
                if (isBanned) "Аккаунт заблокирован" else "Аккаунт разблокирован",
                if (isBanned) "Обратитесь к администратору" else "Доступ к аккаунту восстановлен",
            )
            Users.selectAll().where { Users.id eq targetId }.single().toUserDto()
        }
    }

    suspend fun deleteAccount(id: UUID, request: DeleteAccountRequest) = dbQuery {
        val user = Users.selectAll().where { Users.id eq id }.singleOrNull()
            ?: notFound("Пользователь не найден")
        val valid = BCrypt.verifyer().verify(request.password.toCharArray(), user[Users.passwordHash]).verified
        if (!valid) unauthorized("Пароль указан неверно")
        val now = Instant.now()
        reviewService.deleteAllForUser(id)
        LoginAttempts.deleteWhere { LoginAttempts.phone eq user[Users.phone] }
        Reports.deleteWhere { Reports.fromUserId eq id }
        Messages.deleteWhere { Messages.senderId eq id }
        ConversationParticipants.deleteWhere { ConversationParticipants.userId eq id }
        Favorites.deleteWhere { Favorites.userId eq id }
        WaitlistEntries.deleteWhere { WaitlistEntries.userId eq id }
        EventReminders.deleteWhere { EventReminders.userId eq id }
        PasswordResetRequests.deleteWhere { PasswordResetRequests.userId eq id }
        EventParticipants.update({
            (EventParticipants.userId eq id) and EventParticipants.leftAt.isNull()
        }) { it[leftAt] = now }
        AuthSessions.update({ AuthSessions.userId eq id }) { it[revokedAt] = now }
        Notifications.deleteWhere { Notifications.userId eq id }
        Users.update({ Users.id eq id }) {
            it[phone] = "del${UUID.randomUUID().toString().replace("-", "").take(16)}"
            it[passwordHash] = UUID.randomUUID().toString()
            it[email] = null
            it[consentVersion] = null
            it[consentAt] = null
            it[firstName] = "Удалённый"
            it[lastName] = "пользователь"
            it[avatar] = "user-male-circle--v2"
            it[city] = null
            it[bio] = null
            it[age] = null
            it[gender] = null
            it[isVisible] = false
            it[role] = UserRole.user.name
            it[isActive] = false
            it[isBanned] = true
            it[updatedAt] = now
        }
        avatarService.deleteUploadedAvatar(user[Users.avatar])
    }

    suspend fun update(id: UUID, request: UpdateUserRequest): UserDto {
        if (request.firstName != null && request.firstName.isBlank()) badRequest("Имя не может быть пустым")
        if (request.firstName != null && request.firstName.trim().length > 100) badRequest("Имя не может быть длиннее 100 символов")
        if (request.lastName != null && request.lastName.trim().length > 100) badRequest("Фамилия не может быть длиннее 100 символов")
        if (request.city != null && request.city.trim().length > 100) badRequest("Название города не может быть длиннее 100 символов")
        if (request.avatar != null && request.avatar.length > 500) badRequest("Ссылка на аватар не может быть длиннее 500 символов")
        AuthService.validateAge(request.age)
        val normalizedEmail = request.email?.nullIfBlank()?.lowercase()
        if (normalizedEmail != null && !EMAIL_REGEX.matches(normalizedEmail)) {
            badRequest("Введите корректный email")
        }
        return dbQuery {
            Users.selectAll().where { Users.id eq id }.singleOrNull() ?: notFound("Пользователь не найден")
            if (normalizedEmail != null) {
                val duplicate = Users.selectAll().where {
                    (Users.email eq normalizedEmail) and (Users.id neq id)
                }.singleOrNull()
                if (duplicate != null) conflict("Пользователь с таким email уже существует")
            }
            Users.update({ Users.id eq id }) {
                request.firstName?.let { value -> it[firstName] = value.trim() }
                request.lastName?.let { value -> it[lastName] = value.trim() }
                if (request.email != null) it[email] = normalizedEmail
                request.avatar?.let { value -> it[avatar] = value }
                if (request.city != null) it[city] = request.city.nullIfBlank()
                if (request.bio != null) it[bio] = request.bio.nullIfBlank()
                if (request.age != null || request.clearAge) it[age] = request.age
                request.gender?.let { value -> it[gender] = value.name }
                request.isVisible?.let { value -> it[isVisible] = value }
                it[updatedAt] = Instant.now()
            }
            Users.selectAll().where { Users.id eq id }.single().toUserDto()
        }
    }
}
