package ru.mero.backend

import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import java.time.Instant
import java.util.UUID

class EventChatService(private val chatService: ChatService) {
    suspend fun participants(eventId: UUID, userId: UUID): List<ParticipantDto> = dbQuery {
        chatService.requireEventAccess(eventId, userId)
        (EventParticipants innerJoin Users)
            .select(Users.id, Users.firstName, Users.lastName, Users.avatar)
            .where {
                (EventParticipants.eventId eq eventId) and EventParticipants.leftAt.isNull() and
                    (Users.isActive eq true) and (Users.isBanned eq false) and (Users.isVisible eq true)
            }
            .orderBy(EventParticipants.createdAt)
            .map { row ->
                ParticipantDto(
                    row[Users.id].toString(),
                    listOf(row[Users.firstName], row[Users.lastName]).joinToString(" ").trim(),
                    row[Users.avatar],
                )
            }
    }

    suspend fun open(eventId: UUID, userId: UUID): EventChatDto = dbQuery {
        val event = Events.selectAll().where { Events.id eq eventId }.singleOrNull()
            ?: notFound("Событие не найдено")
        chatService.requireEventAccess(eventId, userId)
        val chatId = eventChatId(eventId)
        val now = Instant.now()
        Conversations.insertIgnore {
            it[id] = chatId
            it[Conversations.eventId] = eventId
            it[createdAt] = now
        }
        ConversationParticipants.insertIgnore {
            it[conversationId] = chatId
            it[ConversationParticipants.userId] = userId
            it[lastReadAt] = null
        }
        val participants = EventParticipants.selectAll().where {
            (EventParticipants.eventId eq eventId) and EventParticipants.leftAt.isNull()
        }.count().toInt()
        val createdAt = Conversations.selectAll().where { Conversations.id eq chatId }
            .single()[Conversations.createdAt]
        EventChatDto(
            id = chatId.toString(),
            eventId = eventId.toString(),
            title = event[Events.title],
            participantsCount = participants,
            createdAt = createdAt.toString(),
        )
    }

    suspend fun messages(eventId: UUID, userId: UUID): List<MessageDto> {
        val chat = open(eventId, userId)
        return chatService.messages(parseUuid(chat.id), userId)
    }

    suspend fun send(eventId: UUID, userId: UUID, text: String): MessageDto {
        val chat = open(eventId, userId)
        return chatService.send(parseUuid(chat.id), userId, text)
    }

    private fun eventChatId(eventId: UUID): UUID =
        UUID.nameUUIDFromBytes("event:$eventId".toByteArray())
}
