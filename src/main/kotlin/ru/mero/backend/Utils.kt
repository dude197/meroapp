package ru.mero.backend

import org.jetbrains.exposed.sql.ResultRow
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

fun parseUuid(value: String, field: String = "id"): UUID = try {
    UUID.fromString(value)
} catch (_: IllegalArgumentException) {
    badRequest("Поле $field содержит некорректный идентификатор")
}

fun parseInstant(value: String, field: String): Instant = try {
    Instant.parse(value)
} catch (_: DateTimeParseException) {
    badRequest("Поле $field должно содержать дату в формате ISO-8601, например 2026-12-01T18:00:00Z")
}

fun String?.nullIfBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

fun ResultRow.toUserDto(): UserDto = UserDto(
    id = this[Users.id].toString(),
    firstName = this[Users.firstName],
    lastName = this[Users.lastName],
    phone = this[Users.phone],
    email = this[Users.email],
    avatar = this[Users.avatar],
    city = this[Users.city],
    bio = this[Users.bio],
    age = this[Users.age],
    gender = this[Users.gender]?.let { value -> Gender.entries.find { it.name == value } },
    rating = this[Users.rating],
    meetings = this[Users.meetings],
    friends = this[Users.friends],
    isVisible = this[Users.isVisible],
    role = UserRole.entries.find { it.name == this[Users.role] } ?: UserRole.user,
    isActive = this[Users.isActive],
    isBanned = this[Users.isBanned],
)

fun UserDto.isAdministrator(): Boolean = role != UserRole.user

fun ResultRow.toEventDto(currentParticipants: Int = 0): EventDto = EventDto(
    id = this[Events.id].toString(),
    title = this[Events.title],
    description = this[Events.description],
    emoji = this[Events.emoji],
    tag = this[Events.tag],
    lat = this[Events.lat],
    lng = this[Events.lng],
    address = this[Events.address],
    city = this[Events.city],
    startAt = this[Events.startAt].toString(),
    endAt = this[Events.endAt]?.toString(),
    isFree = this[Events.isFree],
    price = this[Events.price]?.toDouble(),
    photoUrl = this[Events.photoUrl],
    status = EventStatus.entries.find { it.name == this[Events.status] } ?: EventStatus.active,
    isHot = this[Events.isHot],
    priority = this[Events.priority],
    maxParticipants = this[Events.maxParticipants],
    currentParticipants = currentParticipants,
    ageMin = this[Events.ageMin],
    createdByAdminId = this[Events.createdByAdminId].toString(),
    createdAt = this[Events.createdAt].toString(),
    moderationStatus = ModerationStatus.entries.find { it.name == this[Events.moderationStatus] }
        ?: ModerationStatus.approved,
    moderationComment = this[Events.moderationComment],
    moderatedBy = this[Events.moderatedBy]?.toString(),
    moderatedAt = this[Events.moderatedAt]?.toString(),
)
