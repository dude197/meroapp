package ru.mero.backend

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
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
}
