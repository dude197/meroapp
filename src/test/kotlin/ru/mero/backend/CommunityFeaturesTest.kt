package ru.mero.backend

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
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
import kotlin.test.assertTrue

class CommunityFeaturesTest {
    @Test
    fun `favorites are idempotent and removable`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val user = client.register("+79000000080", "Пользователь")
        val admin = client.admin()
        val event = client.createEvent(admin.token, EventRequestBuilder.future())

        repeat(2) {
            val response = client.post("/api/v1/events/${event.id}/favorite") { bearer(user.token) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(response.body<FavoriteStatusResponse>().isFavorite)
        }
        assertEquals(event.id, client.get("/api/v1/users/me/favorites") { bearer(user.token) }.body<List<EventDto>>().single().id)
        val removed = client.delete("/api/v1/events/${event.id}/favorite") { bearer(user.token) }
        assertFalse(removed.body<FavoriteStatusResponse>().isFavorite)
        assertTrue(client.get("/api/v1/users/me/favorites") { bearer(user.token) }.body<List<EventDto>>().isEmpty())
    }

    @Test
    fun `reviews require finished participation and update organizer rating`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val user = client.register("+79000000081", "Участник")
        val other = client.register("+79000000082", "Другой")
        val admin = client.admin()
        val request = EventRequestBuilder.future()
        val event = client.createEvent(admin.token, request)
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(user.token) }.status)
        assertEquals(
            HttpStatusCode.Conflict,
            client.post("/api/v1/events/${event.id}/reviews") {
                bearer(user.token)
                contentType(ContentType.Application.Json)
                setBody(ReviewRequest(5, "Досрочно"))
            }.status,
        )
        val finishedAt = Instant.now()
        assertEquals(
            HttpStatusCode.OK,
            client.put("/api/v1/events/${event.id}") {
                bearer(admin.token)
                contentType(ContentType.Application.Json)
                setBody(
                    request.copy(
                        startAt = finishedAt.minus(2, ChronoUnit.HOURS).toString(),
                        endAt = finishedAt.minus(1, ChronoUnit.HOURS).toString(),
                        status = EventStatus.finished,
                    ),
                )
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/events/${event.id}/reviews") {
                bearer(other.token)
                contentType(ContentType.Application.Json)
                setBody(ReviewRequest(5))
            }.status,
        )
        val review = client.post("/api/v1/events/${event.id}/reviews") {
            bearer(user.token)
            contentType(ContentType.Application.Json)
            setBody(ReviewRequest(5, "Отлично"))
        }
        assertEquals(HttpStatusCode.Created, review.status)
        val reviewId = review.body<ReviewDto>().id
        assertEquals("Участник", review.body<ReviewDto>().userName)
        assertEquals(5.0, client.get("/api/v1/users/me") { bearer(admin.token) }.body<UserDto>().rating)
        assertEquals("Участник", client.get("/api/v1/events/${event.id}/reviews") { bearer(user.token) }.body<List<ReviewDto>>().single().userName)

        client.post("/api/v1/events/${event.id}/reviews") {
            bearer(user.token)
            contentType(ContentType.Application.Json)
            setBody(ReviewRequest(3, "Обновление"))
        }
        assertEquals(3.0, client.get("/api/v1/users/me") { bearer(admin.token) }.body<UserDto>().rating)
        assertEquals(1, client.get("/api/v1/events/${event.id}/reviews") { bearer(user.token) }.body<List<ReviewDto>>().size)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/users/me/reviews/$reviewId") { bearer(user.token) }.status)
        assertEquals(0.0, client.get("/api/v1/users/me") { bearer(admin.token) }.body<UserDto>().rating)
    }

    @Test
    fun `reports support user ownership and moderator resolution`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val user = client.register("+79000000083", "Заявитель")
        val admin = client.admin()
        val event = client.createEvent(admin.token, EventRequestBuilder.future())
        val created = client.post("/api/v1/reports") {
            bearer(user.token)
            contentType(ContentType.Application.Json)
            setBody(CreateReportRequest(ReportReason.spam, onEventId = event.id, comment = "Спам"))
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val report = created.body<ReportDto>()
        assertEquals(event.id, report.onEventId)
        assertFalse(report.isResolved)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/admin/reports") { bearer(user.token) }.status)
        assertEquals(report.id, client.get("/api/v1/reports") { bearer(user.token) }.body<List<ReportDto>>().single().id)

        val resolved = client.patch("/api/v1/admin/reports/${report.id}") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(UpdateReportRequest(true))
        }
        assertEquals(HttpStatusCode.OK, resolved.status)
        assertTrue(resolved.body<ReportDto>().isResolved)
        assertEquals(admin.user.id, resolved.body<ReportDto>().resolvedByAdminId)
        assertTrue(client.get("/api/v1/notifications") { bearer(user.token) }.body<List<NotificationDto>>().any { it.title == "Жалоба рассмотрена" })
        assertTrue(client.get("/api/v1/admin/reports?isResolved=false") { bearer(admin.token) }.body<List<ReportDto>>().isEmpty())
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("/api/v1/reports") {
                bearer(user.token)
                contentType(ContentType.Application.Json)
                setBody(CreateReportRequest(ReportReason.other, onEventId = event.id, onUserId = user.user.id))
            }.status,
        )
    }

    @Test
    fun `waitlist promotes first queued user after cancellation`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val first = client.register("+79000000084", "Первый")
        val second = client.register("+79000000085", "Второй")
        val admin = client.admin()
        val event = client.createEvent(admin.token, EventRequestBuilder.future(maxParticipants = 1))
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(first.token) }.status)
        assertEquals(HttpStatusCode.Conflict, client.post("/api/v1/events/${event.id}/join") { bearer(second.token) }.status)

        repeat(2) {
            val queued = client.post("/api/v1/events/${event.id}/waitlist") { bearer(second.token) }
            assertEquals(HttpStatusCode.Created, queued.status)
            assertEquals(1, queued.body<WaitlistStatusDto>().position)
        }
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/events/${event.id}/join") { bearer(first.token) }.status)
        assertEquals(event.id, client.get("/api/v1/users/me/events") { bearer(second.token) }.body<List<EventDto>>().single().id)
        assertTrue(client.get("/api/v1/notifications") { bearer(second.token) }.body<List<NotificationDto>>().any { it.title == "Место освободилось" })
    }

    @Test
    fun `scheduler sends reminders once and finishes elapsed events`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val user = client.register("+79000000086", "Участник")
        val admin = client.admin()
        val now = Instant.now()
        val upcoming = client.createEvent(
            admin.token,
            EventRequestBuilder.future(startAt = now.plus(23, ChronoUnit.HOURS)),
        )
        val elapsed = client.createEvent(
            admin.token,
            EventRequestBuilder.future(
                startAt = now.minus(2, ChronoUnit.DAYS),
                endAt = now.minus(1, ChronoUnit.DAYS),
            ),
        )
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${upcoming.id}/join") { bearer(user.token) }.status)

        EventService().processScheduledEvents(now)
        val firstNotifications = client.get("/api/v1/notifications") { bearer(user.token) }.body<List<NotificationDto>>()
        assertEquals(1, firstNotifications.count { it.title == "Напоминание о событии" })
        val finished = client.get("/api/v1/admin/events?status=finished") { bearer(admin.token) }.body<List<EventDto>>()
        assertTrue(finished.any { it.id == elapsed.id })
        EventService().processScheduledEvents(now)
        assertEquals(firstNotifications.size, client.get("/api/v1/notifications") { bearer(user.token) }.body<List<NotificationDto>>().size)
    }

    private fun testConfig() = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-community-features-test-secret-long",
        seedDemoAdmin = true,
        schedulerEnabled = false,
    )

    private suspend fun HttpClient.register(phone: String, firstName: String): AuthResponse {
        val response = post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(phone, "password123", firstName, age = 20))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private suspend fun HttpClient.admin(): AuthResponse {
        val response = post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("+79000000001", "admin123"))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return response.body()
    }

    private suspend fun HttpClient.createEvent(token: String, request: EventRequest): EventDto {
        val response = post("/api/v1/events") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}

private object EventRequestBuilder {
    fun future(
        startAt: Instant = Instant.now().plus(1, ChronoUnit.DAYS),
        endAt: Instant? = null,
        maxParticipants: Int = 0,
    ) = EventRequest(
        title = "Тестовое событие",
        lat = 55.7558,
        lng = 37.6173,
        city = "Москва",
        startAt = startAt.toString(),
        endAt = endAt?.toString(),
        maxParticipants = maxParticipants,
    )
}
