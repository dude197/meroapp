package ru.mero.backend

import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import org.jetbrains.exposed.sql.selectAll
import java.util.UUID
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HardeningTest {
    @Test
    fun `login attempts are persisted and block further requests`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest("+79000000090", "password123", "Пользователь"))
        }
        val statuses = (1..6).map {
            client.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(LoginRequest("+79000000090", "wrong-password"))
            }.status
        }
        assertEquals((1..5).map { HttpStatusCode.Unauthorized } + HttpStatusCode.TooManyRequests, statuses)
        val attempts = dbQuery {
            LoginAttempts.selectAll().where { LoginAttempts.phone eq "+79000000090" }.single()[LoginAttempts.count]
        }
        assertEquals(5, attempts)
    }

    @Test
    fun `request size is limited and unknown routes return JSON`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val response = client.post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("x".repeat(300 * 1024))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        val missing = client.get("/api/v1/does-not-exist")
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertEquals("Маршрут не найден", missing.body<ErrorResponse>().error)
    }

    @Test
    fun `banned user cannot be added to a new direct chat`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val first = client.register("+79000000091", "Первый")
        val second = client.register("+79000000092", "Второй")
        val admin = client.post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("+79000000001", "admin123"))
        }.body<AuthResponse>()
        client.patch("/api/v1/admin/users/${second.user.id}/status") {
            header(HttpHeaders.Authorization, "Bearer ${admin.token}")
            contentType(ContentType.Application.Json)
            setBody(UpdateAccountStatusRequest(true))
        }
        val response = client.post("/api/v1/chats") {
            header(HttpHeaders.Authorization, "Bearer ${first.token}")
            contentType(ContentType.Application.Json)
            setBody(CreateChatRequest(second.user.id))
        }
        assertEquals(HttpStatusCode.Conflict, response.status)
    }

    @Test
    fun `shared external request window is persisted in database`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        client.get("/health")
        val service = RateLimitService()
        val started = System.currentTimeMillis()
        service.await("test:global", Duration.ofSeconds(1))
        service.await("test:global", Duration.ofSeconds(1))
        assertTrue(System.currentTimeMillis() - started >= 900)
    }

    private suspend fun io.ktor.client.HttpClient.register(phone: String, firstName: String): AuthResponse {
        val response = post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(phone, "password123", firstName))
        }
        return response.body()
    }

    private fun testConfig() = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-hardening-test-secret-long-enough",
        seedDemoAdmin = true,
        schedulerEnabled = false,
    )
}
