package ru.mero.backend

import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.count
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import java.time.Instant
import java.util.UUID

class FavoriteService {
    suspend fun add(eventId: UUID, userId: UUID): FavoriteStatusResponse = dbQuery {
        Events.selectAll().where { Events.id eq eventId }.singleOrNull() ?: notFound("Событие не найдено")
        Favorites.insertIgnore {
            it[Favorites.eventId] = eventId
            it[Favorites.userId] = userId
            it[createdAt] = Instant.now()
        }
        FavoriteStatusResponse(eventId.toString(), true)
    }

    suspend fun remove(eventId: UUID, userId: UUID): FavoriteStatusResponse = dbQuery {
        Events.selectAll().where { Events.id eq eventId }.singleOrNull() ?: notFound("Событие не найдено")
        Favorites.deleteWhere { (Favorites.eventId eq eventId) and (Favorites.userId eq userId) }
        FavoriteStatusResponse(eventId.toString(), false)
    }

    suspend fun list(userId: UUID): List<EventDto> = dbQuery {
        val rows = (Favorites innerJoin Events).selectAll().where { Favorites.userId eq userId }
            .orderBy(Events.startAt to SortOrder.ASC).toList()
        val ids = rows.map { it[Events.id] }
        val count = EventParticipants.userId.count()
        val counts = if (ids.isEmpty()) emptyMap() else {
            EventParticipants.select(EventParticipants.eventId, count)
                .where { (EventParticipants.eventId inList ids) and EventParticipants.leftAt.isNull() }
                .groupBy(EventParticipants.eventId)
                .associate { it[EventParticipants.eventId] to it[count].toInt() }
        }
        rows.map { it.toEventDto(counts[it[Events.id]] ?: 0) }
    }
}
