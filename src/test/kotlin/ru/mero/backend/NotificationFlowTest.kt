package ru.mero.backend

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationFlowTest {
    @Test
    fun `event lifecycle creates owned manageable notifications`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val user = client.register("+79000000060", "Участник")
        val other = client.register("+79000000061", "Другой")
        val admin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("+79000000001", "admin123"))
        }.body<AuthResponse>()
        val request = EventRequest(
            title = "Событие с уведомлениями",
            lat = 55.7558,
            lng = 37.6173,
            city = "Москва",
            startAt = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
        )
        val created = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val event = created.body<EventDto>()
        assertEquals(1, client.notifications(admin.token).size)
        assertEquals("Событие создано", client.notifications(admin.token).single().title)

        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(user.token) }.status)
        val joined = client.notifications(user.token).single()
        assertEquals("Вы идёте на событие!", joined.title)
        assertFalse(joined.isRead)
        assertEquals(1, client.unread(user.token))
        assertEquals(HttpStatusCode.NotFound, client.post("/api/v1/notifications/${joined.id}/read") { bearer(other.token) }.status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/v1/notifications/${joined.id}") { bearer(other.token) }.status)

        assertEquals(
            HttpStatusCode.OK,
            client.put("/api/v1/events/${event.id}") {
                bearer(admin.token)
                contentType(ContentType.Application.Json)
                setBody(request.copy(title = "Обновлённое событие"))
            }.status,
        )
        assertTrue(client.notifications(user.token).any { it.title == "Событие обновлено" })
        assertEquals(2, client.unread(user.token))

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/events/${event.id}/join") { bearer(user.token) }.status)
        val leave = client.notifications(user.token).single { it.title == "Запись отменена" }
        assertEquals(3, client.notifications(user.token).size)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/notifications/${leave.id}") { bearer(user.token) }.status)
        assertEquals(2, client.notifications(user.token).size)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/events/${event.id}/join") { bearer(user.token) }.status)
        assertEquals(2, client.notifications(user.token).size)

        assertEquals(HttpStatusCode.NoContent, client.post("/api/v1/notifications/read-all") { bearer(user.token) }.status)
        assertEquals(0, client.unread(user.token))
        assertTrue(client.notifications(user.token).all { it.isRead })

        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(user.token) }.status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/events/${event.id}") { bearer(admin.token) }.status)
        val notifications = client.notifications(user.token)
        val deletion = notifications.single { it.title == "Событие удалено" }
        assertEquals("Обновлённое событие", deletion.body)
        assertNull(deletion.eventId)
        assertTrue(notifications.all { it.eventId == null })

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/notifications") { bearer(user.token) }.status)
        assertTrue(client.notifications(user.token).isEmpty())
    }

    private suspend fun HttpClient.notifications(token: String): List<NotificationDto> =
        get("/api/v1/notifications") { bearer(token) }.body()

    private suspend fun HttpClient.unread(token: String): Int =
        get("/api/v1/notifications/unread-count") { bearer(token) }.body<UnreadCountResponse>().count

    private suspend fun HttpClient.register(phone: String, firstName: String): AuthResponse {
        val response = post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(phone = phone, password = "password123", firstName = firstName))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private fun testConfig() = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-notification-test-secret-long-enough",
        seedDemoAdmin = true,
        schedulerEnabled = false,
    )

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}
