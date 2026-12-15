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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdminAccessTest {
    @Test
    fun `admin permissions cannot be escalated and event lifecycle is manageable`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }

        val registration = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                """{
                    "phone":"+79000000040",
                    "password":"password123",
                    "firstName":"Пользователь",
                    "lastName":"Без прав",
                    "role":"admin"
                }""",
            )
        }
        assertEquals(HttpStatusCode.Created, registration.status)
        val user = registration.body<AuthResponse>()
        assertEquals(UserRole.user, user.user.role)

        val roleChange = client.put("/api/v1/users/me") {
            bearer(user.token)
            contentType(ContentType.Application.Json)
            setBody("""{"firstName":"Пользователь","role":"admin"}""")
        }
        assertEquals(HttpStatusCode.OK, roleChange.status)
        assertEquals(UserRole.user, roleChange.body<UserDto>().role)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/admin/users") { bearer(user.token) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/admin/events") { bearer(user.token) }.status)

        val admin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("+79000000001", "admin123"))
        }.body<AuthResponse>()
        val users = client.get("/api/v1/admin/users") { bearer(admin.token) }
        assertEquals(HttpStatusCode.OK, users.status)
        assertTrue(users.body<List<UserDto>>().any { it.id == user.user.id })
        assertEquals(
            HttpStatusCode.Forbidden,
            client.put("/api/v1/users/${admin.user.id}") {
                bearer(user.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateUserRequest(firstName = "Подмена"))
            }.status,
        )

        val request = EventRequest(
            title = "Черновик события",
            lat = 55.7558,
            lng = 37.6173,
            city = "Москва",
            startAt = Instant.now().plus(2, ChronoUnit.DAYS).toString(),
            status = EventStatus.draft,
        )
        val created = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val event = created.body<EventDto>()
        assertEquals(admin.user.id, event.createdByAdminId)
        assertTrue(client.get("/api/v1/events") { bearer(user.token) }.body<List<EventDto>>().isEmpty())

        val drafts = client.get("/api/v1/admin/events?status=draft") { bearer(admin.token) }
        assertEquals(HttpStatusCode.OK, drafts.status)
        assertEquals(event.id, drafts.body<List<EventDto>>().single().id)
        assertEquals(
            HttpStatusCode.BadRequest,
            client.get("/api/v1/admin/events?status=unknown") { bearer(admin.token) }.status,
        )

        assertEquals(
            HttpStatusCode.Forbidden,
            client.put("/api/v1/events/${event.id}") {
                bearer(user.token)
                contentType(ContentType.Application.Json)
                setBody(request.copy(status = EventStatus.active))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/api/v1/events/${event.id}") { bearer(user.token) }.status,
        )

        val published = client.put("/api/v1/events/${event.id}") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(request.copy(title = "Опубликованное событие", status = EventStatus.active))
        }
        assertEquals(HttpStatusCode.OK, published.status)
        assertEquals("Опубликованное событие", published.body<EventDto>().title)
        assertEquals(admin.user.id, published.body<EventDto>().createdByAdminId)
        assertEquals(event.id, client.get("/api/v1/events") { bearer(user.token) }.body<List<EventDto>>().single().id)

        assertEquals(
            HttpStatusCode.OK,
            client.put("/api/v1/events/${event.id}") {
                bearer(admin.token)
                contentType(ContentType.Application.Json)
                setBody(request.copy(status = EventStatus.cancelled))
            }.status,
        )
        assertTrue(client.get("/api/v1/events") { bearer(user.token) }.body<List<EventDto>>().isEmpty())
        assertEquals(
            event.id,
            client.get("/api/v1/admin/events?status=cancelled") { bearer(admin.token) }
                .body<List<EventDto>>().single().id,
        )
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/events/${event.id}") { bearer(admin.token) }.status,
        )
        assertEquals(HttpStatusCode.NotFound, client.get("/api/v1/events/${event.id}") { bearer(admin.token) }.status)
    }

    @Test
    fun `moderator admin and superAdmin have different permissions`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val user = client.registerUser("+79000000050", "Пользователь")
        val moderator = client.registerUser("+79000000051", "Модератор")
        val admin = client.registerUser("+79000000052", "Администратор")
        val root = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("+79000000001", "admin123"))
        }.body<AuthResponse>()
        assertEquals(UserRole.superAdmin, root.user.role)

        assertEquals(
            UserRole.moderator,
            client.patch("/api/v1/admin/users/${moderator.user.id}/role") {
                bearer(root.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateRoleRequest(UserRole.moderator))
            }.body<UserDto>().role,
        )
        assertEquals(
            UserRole.admin,
            client.patch("/api/v1/admin/users/${admin.user.id}/role") {
                bearer(root.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateRoleRequest(UserRole.admin))
            }.body<UserDto>().role,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patch("/api/v1/admin/users/${user.user.id}/role") {
                bearer(admin.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateRoleRequest(UserRole.moderator))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.patch("/api/v1/admin/users/${root.user.id}/role") {
                bearer(root.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateRoleRequest(UserRole.admin))
            }.status,
        )

        assertEquals(HttpStatusCode.OK, client.get("/api/v1/admin/events") { bearer(moderator.token) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/admin/users") { bearer(moderator.token) }.status)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.put("/api/v1/users/${user.user.id}") {
                bearer(moderator.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateUserRequest(firstName = "Не разрешено"))
            }.status,
        )
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/admin/users") { bearer(admin.token) }.status)
        assertEquals(
            HttpStatusCode.OK,
            client.put("/api/v1/users/${user.user.id}") {
                bearer(admin.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateUserRequest(city = "Москва"))
            }.status,
        )

        val request = EventRequest(
            title = "Событие модератора",
            lat = 55.7558,
            lng = 37.6173,
            city = "Москва",
            startAt = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
        )
        val created = client.post("/api/v1/events") {
            bearer(moderator.token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val event = created.body<EventDto>()
        assertEquals(moderator.user.id, event.createdByAdminId)
        assertEquals(
            HttpStatusCode.OK,
            client.put("/api/v1/events/${event.id}") {
                bearer(moderator.token)
                contentType(ContentType.Application.Json)
                setBody(request.copy(isHot = true))
            }.status,
        )
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/events/${event.id}/chat") { bearer(moderator.token) }.status)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/api/v1/events/${event.id}") { bearer(moderator.token) }.status,
        )
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/events/${event.id}") { bearer(admin.token) }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patch("/api/v1/admin/users/${moderator.user.id}/role") {
                bearer(user.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateRoleRequest(UserRole.user))
            }.status,
        )
    }

    @Test
    fun `production configuration never seeds the known demo admin`() {
        val strongSecret = "production-secret-${"x".repeat(40)}"
        assertFailsWith<IllegalStateException> {
            AppConfig.fromEnvironment(
                mapOf(
                    "APP_ENV" to "production",
                    "JWT_SECRET" to strongSecret,
                    "DATABASE_URL" to "jdbc:postgresql://localhost/mero",
                    "DATABASE_PASSWORD" to "test-password",
                    "SEED_DEMO_ADMIN" to "true",
                ),
            )
        }
        val config = AppConfig.fromEnvironment(
            mapOf(
                "APP_ENV" to "production",
                "JWT_SECRET" to strongSecret,
                "DATABASE_URL" to "jdbc:postgresql://localhost/mero",
                "DATABASE_PASSWORD" to "test-password",
            ),
        )
        assertFalse(config.seedDemoAdmin)
    }

    private suspend fun HttpClient.registerUser(phone: String, firstName: String): AuthResponse {
        val response = post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(phone = phone, password = "password123", firstName = firstName))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private fun testConfig() = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-admin-test-secret-that-is-long-enough",
        seedDemoAdmin = true,
        schedulerEnabled = false,
    )

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}
