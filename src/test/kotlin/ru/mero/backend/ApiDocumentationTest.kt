package ru.mero.backend

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ApiDocumentationTest {
    @Test
    fun `OpenAPI and Swagger UI are available with local assets`() = testApplication {
        application {
            module(
                AppConfig(
                    databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                    jwtSecret = "mero-documentation-test-secret-long-enough",
                    seedDemoAdmin = false,
                    schedulerEnabled = false,
                ),
            )
        }

        val specification = client.get("/openapi.yaml")
        assertEquals(HttpStatusCode.OK, specification.status)
        val yaml = specification.bodyAsText()
        assertTrue(yaml.startsWith("openapi: 3.0.3"))
        val expectedPaths = listOf(
            "/api/v1/auth/register:",
            "/api/v1/auth/login:",
            "/api/v1/auth/forgot-password:",
            "/api/v1/auth/reset-password:",
            "/api/v1/auth/logout-all:",
            "/api/v1/users/me:",
            "/api/v1/users/me/change-password:",
            "/api/v1/users/me/avatar:",
            "/api/v1/admin/users/{id}/status:",
            "/api/v1/admin/users/{id}/role:",
            "/api/v1/admin/events:",
            "/api/v1/events/{id}/join:",
            "/api/v1/events/{id}/chat/messages:",
            "/api/v1/chats/{id}/messages:",
            "/api/v1/notifications/unread-count:",
            "/api/v1/events/{id}/favorite:",
            "/api/v1/events/{id}/waitlist:",
            "/api/v1/events/{id}/reviews:",
            "/api/v1/users/me/favorites:",
            "/api/v1/reports:",
            "/api/v1/admin/reports:",
            "/api/v1/admin/reports/{id}:",
            "/api/v1/admin/events/{id}/moderation:",
            "/api/v1/chats/{chatId}/messages/{messageId}/moderation:",
            "/api/v1/external/timepad/events:",
        )
        expectedPaths.forEach { path -> assertTrue(yaml.contains(path), "OpenAPI не содержит $path") }

        val docs = client.get("/docs")
        assertEquals(HttpStatusCode.OK, docs.status)
        assertTrue(docs.bodyAsText().contains("SwaggerUIBundle"))
        assertEquals(HttpStatusCode.OK, client.get("/docs/assets/swagger-ui.css").status)
        assertEquals(HttpStatusCode.OK, client.get("/docs/assets/swagger-ui-bundle.js").status)
    }
}
