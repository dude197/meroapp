package ru.mero.backend

import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.or
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.time.Instant
import java.util.UUID

class ChatService {
    suspend fun createDirect(currentUserId: UUID, otherUserId: UUID): ChatDto {
        if (currentUserId == otherUserId) badRequest("Нельзя создать чат с самим собой")
        val chatId = directChatId(currentUserId, otherUserId)
        return dbQuery {
            val target = Users.selectAll().where { Users.id eq otherUserId }.singleOrNull()
                ?: notFound("Пользователь не найден")
            if (!target[Users.isActive] || target[Users.isBanned]) conflict("Пользователь недоступен для нового чата")
            val now = Instant.now()
            Conversations.insertIgnore {
                it[id] = chatId
                it[createdAt] = now
            }
            listOf(currentUserId, otherUserId).forEach { userId ->
                ConversationParticipants.insertIgnore {
                    it[conversationId] = chatId
                    it[ConversationParticipants.userId] = userId
                    it[lastReadAt] = now
                }
            }
            chatDto(chatId, currentUserId)
        }
    }

    suspend fun list(currentUserId: UUID): List<ChatDto> = dbQuery {
        val ids = (ConversationParticipants innerJoin Conversations).selectAll().where {
            (ConversationParticipants.userId eq currentUserId) and Conversations.eventId.isNull()
        }.map { it[ConversationParticipants.conversationId] }
        ids.map { chatDto(it, currentUserId) }.sortedByDescending { it.lastMessage?.createdAt ?: it.createdAt }
    }

    suspend fun messages(chatId: UUID, currentUserId: UUID): List<MessageDto> = dbQuery {
        requireMembership(chatId, currentUserId)
        requireConversationAccess(chatId, currentUserId)
        val readStartedAt = Instant.now()
        val rows = Messages.selectAll().where { Messages.conversationId eq chatId }
            .orderBy(Messages.createdAt to SortOrder.ASC)
            .toList()
        val readUntil = rows.lastOrNull()?.get(Messages.createdAt) ?: readStartedAt
        ConversationParticipants.update({
            (ConversationParticipants.conversationId eq chatId) and
                (ConversationParticipants.userId eq currentUserId) and
                (ConversationParticipants.lastReadAt.isNull() or
                    (ConversationParticipants.lastReadAt less readUntil))
        }) { it[lastReadAt] = readUntil }
        rows.map { it.toMessageDto() }
    }

    suspend fun send(chatId: UUID, senderId: UUID, text: String): MessageDto {
        val normalized = text.trim()
        if (normalized.isEmpty() || normalized.length > 2000) {
            badRequest("Сообщение должно содержать от 1 до 2000 символов")
        }
        return dbQuery {
            requireMembership(chatId, senderId)
            requireConversationAccess(chatId, senderId)
            val id = UUID.randomUUID()
            val now = Instant.now()
            Messages.insert {
                it[Messages.id] = id
                it[conversationId] = chatId
                it[Messages.senderId] = senderId
                it[Messages.text] = normalized
                it[createdAt] = now
            }
            ConversationParticipants.update({
                (ConversationParticipants.conversationId eq chatId) and
                    (ConversationParticipants.userId eq senderId)
            }) { it[lastReadAt] = now }
            Messages.selectAll().where { Messages.id eq id }.single().toMessageDto()
        }
    }

    private fun chatDto(chatId: UUID, currentUserId: UUID): ChatDto {
        requireMembership(chatId, currentUserId)
        val other = (ConversationParticipants innerJoin Users).selectAll().where {
            (ConversationParticipants.conversationId eq chatId) and
                (ConversationParticipants.userId neq currentUserId)
        }.singleOrNull() ?: notFound("Собеседник не найден")
        val lastMessage = Messages.selectAll().where { Messages.conversationId eq chatId }
            .orderBy(Messages.createdAt to SortOrder.DESC)
            .limit(1)
            .firstOrNull()?.toMessageDto()
        val participant = ConversationParticipants.selectAll().where {
            (ConversationParticipants.conversationId eq chatId) and
                (ConversationParticipants.userId eq currentUserId)
        }.single()
        val lastReadAt = participant[ConversationParticipants.lastReadAt]
        val unread = Messages.selectAll().where {
            val base = (Messages.conversationId eq chatId) and
                (Messages.senderId neq currentUserId) and
                (Messages.isHidden eq false)
            if (lastReadAt == null) base else base and (Messages.createdAt greater lastReadAt)
        }.count().toInt()
        val createdAt = Conversations.selectAll().where { Conversations.id eq chatId }
            .single()[Conversations.createdAt]
        return ChatDto(chatId.toString(), other.toUserDto(), lastMessage, unread, createdAt.toString())
    }

    internal fun requireReportAccess(chatId: UUID, userId: UUID) {
        requireMembership(chatId, userId)
        requireConversationAccess(chatId, userId)
    }

    private fun requireConversationAccess(chatId: UUID, userId: UUID) {
        val eventId = Conversations.selectAll().where { Conversations.id eq chatId }
            .singleOrNull()?.get(Conversations.eventId) ?: return
        requireEventAccess(eventId, userId)
    }

    internal fun requireEventAccess(eventId: UUID, userId: UUID) {
        val role = Users.selectAll().where { Users.id eq userId }.singleOrNull()
            ?.get(Users.role)?.let { value -> UserRole.entries.find { it.name == value } }
            ?: unauthorized()
        if (role != UserRole.user) return
        val event = Events.selectAll().where { Events.id eq eventId }.singleOrNull()
            ?: notFound("Событие не найдено")
        if (event[Events.moderationStatus] == ModerationStatus.rejected.name) {
            forbidden("Чат скрыт модератором")
        }
        EventParticipants.selectAll().where {
            (EventParticipants.eventId eq eventId) and
                (EventParticipants.userId eq userId) and EventParticipants.leftAt.isNull()
        }.singleOrNull() ?: forbidden("Чат доступен только участникам события")
    }

    private fun requireMembership(chatId: UUID, userId: UUID) {
        ConversationParticipants.selectAll().where {
            (ConversationParticipants.conversationId eq chatId) and
                (ConversationParticipants.userId eq userId)
        }.singleOrNull() ?: notFound("Чат не найден")
    }

    private fun directChatId(first: UUID, second: UUID): UUID {
        val key = listOf(first.toString(), second.toString()).sorted().joinToString(":")
        return UUID.nameUUIDFromBytes(key.toByteArray())
    }

    suspend fun moderateMessage(
        chatId: UUID,
        messageId: UUID,
        moderatorId: UUID,
        request: ModerateMessageRequest,
    ): MessageDto {
        if (request.reason != null && request.reason.length > 500) {
            badRequest("Причина модерации не может быть длиннее 500 символов")
        }
        return dbQuery {
            val message = Messages.selectAll().where {
                (Messages.id eq messageId) and (Messages.conversationId eq chatId)
            }.singleOrNull() ?: notFound("Сообщение не найдено")
            val now = Instant.now()
            Messages.update({ Messages.id eq messageId }) {
                it[isHidden] = true
                it[moderationReason] = request.reason.nullIfBlank()
                it[moderatedBy] = moderatorId
                it[moderatedAt] = now
            }
            createNotification(
                message[Messages.senderId],
                "Сообщение скрыто модератором",
                request.reason.nullIfBlank() ?: "Нарушение правил чата",
                createdAt = now,
            )
            Messages.selectAll().where { Messages.id eq messageId }.single().toMessageDto()
        }
    }

    private fun ResultRow.toMessageDto() = MessageDto(
        id = this[Messages.id].toString(),
        chatId = this[Messages.conversationId].toString(),
        senderId = this[Messages.senderId].toString(),
        text = if (this[Messages.isHidden]) "Сообщение скрыто модератором" else this[Messages.text],
        createdAt = this[Messages.createdAt].toString(),
        isHidden = this[Messages.isHidden],
        moderatedAt = this[Messages.moderatedAt]?.toString(),
    )
}
