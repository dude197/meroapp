package ru.mero.backend

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModerationTest {
    @Test
    fun `local events and chat messages can be moderated with audit data`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val root = client.login()
        val user = client.register("+79000000100", "Пользователь")
        val other = client.register("+79000000101", "Другой")
        val moderator = client.register("+79000000102", "Модератор")
        client.patch("/api/v1/admin/users/${moderator.user.id}/role") {
            bearer(root.token)
            contentType(ContentType.Application.Json)
            setBody(UpdateRoleRequest(UserRole.moderator))
        }

        val event = client.post("/api/v1/events") {
            bearer(root.token)
            contentType(ContentType.Application.Json)
            setBody(
                EventRequest(
                    title = "Локальное событие",
                    lat = 55.7558,
                    lng = 37.6173,
                    city = "Москва",
                    startAt = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
                ),
            )
        }.body<EventDto>()
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(user.token) }.status)

        val rejected = client.patch("/api/v1/admin/events/${event.id}/moderation") {
            bearer(moderator.token)
            contentType(ContentType.Application.Json)
            setBody(ModerateEventRequest(ModerationStatus.rejected, "Нарушение правил"))
        }
        assertEquals(HttpStatusCode.OK, rejected.status)
        assertEquals(ModerationStatus.rejected, rejected.body<EventDto>().moderationStatus)
        assertEquals(moderator.user.id, rejected.body<EventDto>().moderatedBy)
        assertEquals("Нарушение правил", rejected.body<EventDto>().moderationComment)
        assertTrue(client.get("/api/v1/events") { bearer(user.token) }.body<List<EventDto>>().isEmpty())
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/events/${event.id}") { bearer(user.token) }.status)
        assertEquals(HttpStatusCode.Conflict, client.post("/api/v1/events/${event.id}/join") { bearer(other.token) }.status)
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/events/${event.id}") { bearer(root.token) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.patch("/api/v1/admin/events/tp_123/moderation") {
            bearer(root.token)
            contentType(ContentType.Application.Json)
            setBody(ModerateEventRequest(ModerationStatus.rejected))
        }.status)

        val approved = client.patch("/api/v1/admin/events/${event.id}/moderation") {
            bearer(moderator.token)
            contentType(ContentType.Application.Json)
            setBody(ModerateEventRequest(ModerationStatus.approved, "Проверено"))
        }
        assertEquals(ModerationStatus.approved, approved.body<EventDto>().moderationStatus)
        assertTrue(client.get("/api/v1/events") { bearer(user.token) }.body<List<EventDto>>().any { it.id == event.id })

        val chat = client.post("/api/v1/chats") {
            bearer(user.token)
            contentType(ContentType.Application.Json)
            setBody(CreateChatRequest(other.user.id))
        }.body<ChatDto>()
        val message = client.post("/api/v1/chats/${chat.id}/messages") {
            bearer(user.token)
            contentType(ContentType.Application.Json)
            setBody(SendMessageRequest("Недопустимый текст"))
        }.body<MessageDto>()
        val report = client.post("/api/v1/reports") {
            bearer(other.token)
            contentType(ContentType.Application.Json)
            setBody(CreateReportRequest(ReportReason.inappropriate, onMessageId = message.id))
        }.body<ReportDto>()
        assertEquals(null, report.message)
        val inbox = client.get("/api/v1/admin/reports?isResolved=false") { bearer(root.token) }.body<List<ReportDto>>()
        assertEquals(message.text, inbox.single { it.id == report.id }.message?.text)
        assertEquals(HttpStatusCode.NotFound, client.post("/api/v1/reports") {
            bearer(root.token)
            contentType(ContentType.Application.Json)
            setBody(CreateReportRequest(ReportReason.spam, onMessageId = message.id))
        }.status)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patch("/api/v1/chats/${chat.id}/messages/${message.id}/moderation") {
                bearer(other.token)
                contentType(ContentType.Application.Json)
                setBody(ModerateMessageRequest("Нарушение"))
            }.status,
        )
        val moderated = client.patch("/api/v1/chats/${chat.id}/messages/${message.id}/moderation") {
            bearer(moderator.token)
            contentType(ContentType.Application.Json)
            setBody(ModerateMessageRequest("Нарушение правил чата"))
        }
        assertEquals(HttpStatusCode.OK, moderated.status)
        assertTrue(moderated.body<MessageDto>().isHidden)
        assertEquals("Сообщение скрыто модератором", moderated.body<MessageDto>().text)
        val messages = client.get("/api/v1/chats/${chat.id}/messages") { bearer(other.token) }.body<List<MessageDto>>()
        assertTrue(messages.single().isHidden)
        assertEquals("Сообщение скрыто модератором", messages.single().text)
    }

    private fun testConfig() = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-moderation-test-secret-long-enough",
        seedDemoAdmin = true,
        schedulerEnabled = false,
    )

    private suspend fun HttpClient.register(phone: String, firstName: String): AuthResponse {
        val response = post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(phone, "password123", firstName))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private suspend fun HttpClient.login(): AuthResponse {
        val response = post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("+79000000001", "admin123"))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return response.body()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}
