package ru.mero.backend

import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class ReviewService {
    suspend fun upsert(eventId: UUID, userId: UUID, request: ReviewRequest): ReviewDto {
        if (request.rating !in 1..5) badRequest("Оценка должна быть от 1 до 5")
        if (request.comment != null && request.comment.length > 1000) badRequest("Отзыв не может быть длиннее 1000 символов")
        return dbQuery {
            val event = Events.selectAll().where { Events.id eq eventId }.singleOrNull()
                ?: notFound("Событие не найдено")
            val effectiveEnd = event[Events.endAt] ?: event[Events.startAt].plus(6, ChronoUnit.HOURS)
            if (effectiveEnd.isAfter(Instant.now())) {
                conflict("Оставить отзыв можно после завершения события")
            }
            val participation = EventParticipants.selectAll().where {
                (EventParticipants.eventId eq eventId) and (EventParticipants.userId eq userId)
            }.singleOrNull() ?: forbidden("Отзыв доступен только участникам события")
            if (participation[EventParticipants.leftAt]?.isBefore(event[Events.startAt]) == true) {
                forbidden("Вы отменили запись до начала события")
            }
            val now = Instant.now()
            val existing = Reviews.selectAll().where {
                (Reviews.eventId eq eventId) and (Reviews.userId eq userId)
            }.singleOrNull()
            val reviewId = existing?.get(Reviews.id) ?: UUID.randomUUID()
            if (existing == null) {
                Reviews.insert {
                    it[id] = reviewId
                    it[Reviews.eventId] = eventId
                    it[Reviews.userId] = userId
                    it[rating] = request.rating
                    it[comment] = request.comment.nullIfBlank()
                    it[createdAt] = now
                    it[updatedAt] = now
                }
                createNotification(
                    event[Events.createdByAdminId],
                    "Новый отзыв",
                    "${event[Events.title]}: оценка ${request.rating}/5",
                    eventId,
                    now,
                )
            } else {
                Reviews.update({ Reviews.id eq reviewId }) {
                    it[rating] = request.rating
                    it[comment] = request.comment.nullIfBlank()
                    it[updatedAt] = now
                }
            }
            refreshOrganizerRating(event[Events.createdByAdminId])
            (Reviews innerJoin Users).selectAll().where { Reviews.id eq reviewId }.single().toReviewDto(userId)
        }
    }

    suspend fun list(eventId: UUID): List<ReviewDto> = dbQuery {
        Events.selectAll().where { Events.id eq eventId }.singleOrNull() ?: notFound("Событие не найдено")
        (Reviews innerJoin Users).selectAll().where { Reviews.eventId eq eventId }
            .orderBy(Reviews.createdAt to SortOrder.DESC)
            .map { it.toReviewDto(it[Reviews.userId]) }
    }

    suspend fun delete(reviewId: UUID, userId: UUID) = dbQuery {
        val review = Reviews.selectAll().where {
            (Reviews.id eq reviewId) and (Reviews.userId eq userId)
        }.singleOrNull() ?: notFound("Отзыв не найден")
        val organizerId = Events.selectAll().where { Events.id eq review[Reviews.eventId] }
            .single()[Events.createdByAdminId]
        Reviews.deleteWhere { Reviews.id eq reviewId }
        refreshOrganizerRating(organizerId)
    }

    internal fun deleteAllForUser(userId: UUID) {
        val organizerIds = (Reviews innerJoin Events).selectAll().where { Reviews.userId eq userId }
            .map { it[Events.createdByAdminId] }.distinct()
        Reviews.deleteWhere { Reviews.userId eq userId }
        organizerIds.forEach { refreshOrganizerRating(it) }
    }

    private fun refreshOrganizerRating(organizerId: UUID) {
        val eventIds = Events.selectAll().where { Events.createdByAdminId eq organizerId }.map { it[Events.id] }
        val average = if (eventIds.isEmpty()) 0.0 else {
            Reviews.selectAll().where { Reviews.eventId inList eventIds }
                .map { it[Reviews.rating] }.average().takeIf { !it.isNaN() } ?: 0.0
        }
        Users.update({ Users.id eq organizerId }) {
            it[rating] = average
            it[updatedAt] = Instant.now()
        }
    }

    private fun ResultRow.toReviewDto(userId: UUID): ReviewDto {
        val name = if (hasValue(Users.firstName)) {
            "${this[Users.firstName]} ${this[Users.lastName]}".trim()
        } else {
            ""
        }
        return ReviewDto(
            id = this[Reviews.id].toString(),
            eventId = this[Reviews.eventId].toString(),
            userId = userId.toString(),
            userName = name,
            rating = this[Reviews.rating],
            comment = this[Reviews.comment],
            createdAt = this[Reviews.createdAt].toString(),
            updatedAt = this[Reviews.updatedAt].toString(),
        )
    }
}
