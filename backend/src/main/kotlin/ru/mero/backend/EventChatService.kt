package ru.mero.backend

import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import java.time.Instant
import java.util.UUID

class EventChatService(private val chatService: ChatService) {
    // Reading the inbox must not create conversations or advance lastReadAt.
    suspend fun previews(userId: UUID): List<EventChatPreviewDto> = dbQuery {
        exec(
            """
            SELECT ranked.event_id, ranked.sender_id, ranked.body, ranked.created_at, ranked.unread,
                   u.first_name, u.last_name
            FROM (
                SELECT c.event_id, m.sender_id, m.text AS body, m.created_at,
                       ROW_NUMBER() OVER (PARTITION BY c.id ORDER BY m.created_at DESC, m.id DESC) AS position_in_chat,
                       SUM(CASE WHEN m.sender_id <> ep.user_id AND
                           (cp.last_read_at IS NULL OR m.created_at > cp.last_read_at)
                           THEN 1 ELSE 0 END) OVER (PARTITION BY c.id) AS unread
                FROM event_participants ep
                JOIN events e ON e.id = ep.event_id
                JOIN conversations c ON c.event_id = e.id
                JOIN messages m ON m.conversation_id = c.id AND m.is_hidden = FALSE
                LEFT JOIN conversation_participants cp ON cp.conversation_id = c.id AND cp.user_id = ep.user_id
                WHERE ep.user_id = ? AND ep.left_at IS NULL AND e.moderation_status <> 'rejected'
            ) ranked
            LEFT JOIN users u ON u.id = ranked.sender_id AND u.is_visible AND u.is_active AND NOT u.is_banned
            WHERE ranked.position_in_chat = 1
            """.trimIndent(),
            listOf(EventParticipants.userId.columnType to userId),
        ) { rows ->
            buildList {
                while (rows.next()) {
                    val name = listOfNotNull(rows.getString("first_name"), rows.getString("last_name"))
                        .joinToString(" ").trim().ifBlank { null }
                    add(EventChatPreviewDto(
                        rows.getString("event_id"), rows.getString("sender_id"), name,
                        rows.getString("body").take(200), rows.getTimestamp("created_at").toInstant().toString(),
                        rows.getInt("unread"),
                    ))
                }
            }
        }.orEmpty()
    }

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
