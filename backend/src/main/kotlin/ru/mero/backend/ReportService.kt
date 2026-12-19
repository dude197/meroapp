package ru.mero.backend

import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.UUID

class ReportService(private val chats: ChatService) {
    suspend fun create(fromUserId: UUID, request: CreateReportRequest): ReportDto {
        val targets = listOf(request.onUserId, request.onEventId, request.onMessageId)
        if (targets.count { it != null } != 1) badRequest("Укажите ровно один объект жалобы")
        if (request.comment != null && request.comment.length > 2000) badRequest("Комментарий не может быть длиннее 2000 символов")
        val onUserId = request.onUserId?.let { parseUuid(it, "onUserId") }
        val onEventId = request.onEventId?.let { parseUuid(it, "onEventId") }
        val onMessageId = request.onMessageId?.let { parseUuid(it, "onMessageId") }
        if (onUserId == fromUserId) badRequest("Нельзя отправить жалобу на самого себя")
        return dbQuery {
            if (onUserId != null) {
                Users.selectAll().where { Users.id eq onUserId }.singleOrNull() ?: notFound("Пользователь не найден")
            }
            if (onEventId != null) {
                Events.selectAll().where { Events.id eq onEventId }.singleOrNull() ?: notFound("Событие не найдено")
            }
            if (onMessageId != null) {
                val target = Messages.selectAll().where { Messages.id eq onMessageId }.singleOrNull() ?: notFound("Сообщение не найдено")
                chats.requireReportAccess(target[Messages.conversationId], fromUserId)
                if (target[Messages.senderId] == fromUserId || target[Messages.isHidden]) badRequest("Сообщение недоступно для жалобы")
            }
            val id = UUID.randomUUID()
            val now = Instant.now()
            Reports.insert {
                it[Reports.id] = id
                it[Reports.fromUserId] = fromUserId
                it[Reports.onUserId] = onUserId
                it[Reports.onEventId] = onEventId
                it[Reports.onMessageId] = onMessageId
                it[reason] = request.reason.name
                it[comment] = request.comment.nullIfBlank()
                it[createdAt] = now
            }
            Users.selectAll().where { Users.role inList listOf(UserRole.moderator.name, UserRole.admin.name, UserRole.superAdmin.name) }
                .map { it[Users.id] }
                .filter { it != fromUserId }
                .forEach { createNotification(it, "Новая жалоба", "Причина: ${request.reason}", createdAt = now) }
            Reports.selectAll().where { Reports.id eq id }.single().toReportDto()
        }
    }

    suspend fun own(userId: UUID): List<ReportDto> = dbQuery {
        Reports.selectAll().where { Reports.fromUserId eq userId }
            .orderBy(Reports.createdAt to SortOrder.DESC)
            .map { it.toReportDto() }
    }

    suspend fun list(isResolved: Boolean?): List<ReportDto> = dbQuery {
        // Only the moderator endpoint includes the reported message, never the chat history.
        val query = (Reports leftJoin Messages).selectAll()
        if (isResolved != null) query.where { Reports.isResolved eq isResolved }
        query.orderBy(Reports.createdAt to SortOrder.DESC).map { row ->
            val report = row.toReportDto()
            val id = row.getOrNull(Messages.id) ?: return@map report
            val hidden = row[Messages.isHidden]
            report.copy(message = MessageDto(
                id.toString(), row[Messages.conversationId].toString(), row[Messages.senderId].toString(),
                if (hidden) "Сообщение скрыто" else row[Messages.text], row[Messages.createdAt].toString(), hidden
            ))
        }
    }

    suspend fun update(id: UUID, adminId: UUID, isResolved: Boolean): ReportDto = dbQuery {
        val report = Reports.selectAll().where { Reports.id eq id }.singleOrNull() ?: notFound("Жалоба не найдена")
        val now = Instant.now()
        Reports.update({ Reports.id eq id }) {
            it[Reports.isResolved] = isResolved
            it[resolvedByAdminId] = if (isResolved) adminId else null
            it[resolvedAt] = if (isResolved) now else null
        }
        if (isResolved && !report[Reports.isResolved]) {
            createNotification(report[Reports.fromUserId], "Жалоба рассмотрена", "Администратор рассмотрел вашу жалобу", createdAt = now)
        }
        Reports.selectAll().where { Reports.id eq id }.single().toReportDto()
    }

    private fun ResultRow.toReportDto() = ReportDto(
        id = this[Reports.id].toString(),
        fromUserId = this[Reports.fromUserId].toString(),
        onUserId = this[Reports.onUserId]?.toString(),
        onEventId = this[Reports.onEventId]?.toString(),
        onMessageId = this[Reports.onMessageId]?.toString(),
        reason = ReportReason.valueOf(this[Reports.reason]),
        comment = this[Reports.comment],
        isResolved = this[Reports.isResolved],
        resolvedByAdminId = this[Reports.resolvedByAdminId]?.toString(),
        createdAt = this[Reports.createdAt].toString(),
        resolvedAt = this[Reports.resolvedAt]?.toString(),
    )
}
