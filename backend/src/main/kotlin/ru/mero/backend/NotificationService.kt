package ru.mero.backend

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.UUID

class NotificationService {
    suspend fun list(userId: UUID): List<NotificationDto> = dbQuery {
        Notifications.selectAll().where { Notifications.userId eq userId }
            .orderBy(Notifications.createdAt to SortOrder.DESC)
            .limit(100)
            .map {
                NotificationDto(
                    id = it[Notifications.id].toString(),
                    title = it[Notifications.title],
                    body = it[Notifications.body],
                    eventId = it[Notifications.eventId]?.toString(),
                    isRead = it[Notifications.isRead],
                    createdAt = it[Notifications.createdAt].toString(),
                )
            }
    }

    suspend fun markRead(id: UUID, userId: UUID) = dbQuery {
        val updated = Notifications.update({
            (Notifications.id eq id) and (Notifications.userId eq userId)
        }) { it[isRead] = true }
        if (updated == 0) notFound("Уведомление не найдено")
    }

    suspend fun markAllRead(userId: UUID) = dbQuery {
        Notifications.update({ Notifications.userId eq userId }) { it[isRead] = true }
    }

    suspend fun unreadCount(userId: UUID): UnreadCountResponse = dbQuery {
        UnreadCountResponse(
            Notifications.selectAll().where {
                (Notifications.userId eq userId) and (Notifications.isRead eq false)
            }.count().toInt(),
        )
    }

    suspend fun delete(id: UUID, userId: UUID) = dbQuery {
        val deleted = Notifications.deleteWhere {
            (Notifications.id eq id) and (Notifications.userId eq userId)
        }
        if (deleted == 0) notFound("Уведомление не найдено")
    }

    suspend fun deleteAll(userId: UUID) = dbQuery {
        Notifications.deleteWhere { Notifications.userId eq userId }
    }
}

internal fun createNotification(
    userId: UUID,
    title: String,
    body: String,
    eventId: UUID? = null,
    createdAt: Instant = Instant.now(),
) {
    Notifications.insert {
        it[id] = UUID.randomUUID()
        it[Notifications.userId] = userId
        it[Notifications.title] = title
        it[Notifications.body] = body
        it[Notifications.eventId] = eventId
        it[Notifications.createdAt] = createdAt
    }
}
