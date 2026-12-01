package ru.mero.backend

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.UUID

private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

class UserService {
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
