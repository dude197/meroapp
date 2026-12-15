package ru.mero.backend

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import java.io.File
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountManagementTest {
    @Test
    fun `password avatar sessions moderation and account deletion work together`() = testApplication {
        val uploadDirectory = "build/test-uploads/${UUID.randomUUID()}"
        application { module(testConfig(uploadDirectory)) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val registered = client.register()
        val userId = registered.user.id

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/api/v1/users/me/change-password") {
                bearer(registered.token)
                contentType(ContentType.Application.Json)
                setBody(ChangePasswordRequest("wrong", "new-password123"))
            }.status,
        )
        val secondSession = client.login(password = "password123").body<AuthResponse>()
        assertEquals(
            HttpStatusCode.NoContent,
            client.post("/api/v1/users/me/change-password") {
                bearer(registered.token)
                contentType(ContentType.Application.Json)
                setBody(ChangePasswordRequest("password123", "new-password123"))
            }.status,
        )
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/users/me") { bearer(registered.token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(secondSession.token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.login(password = "password123").status)
        assertEquals(HttpStatusCode.OK, client.login(password = "new-password123").status)

        val recovery = client.post("/api/v1/auth/forgot-password") {
            contentType(ContentType.Application.Json)
            setBody(ForgotPasswordRequest("+79000000070"))
        }
        assertEquals(HttpStatusCode.OK, recovery.status)
        val code = recovery.body<ForgotPasswordResponse>().debugCode
        assertNotNull(code)
        assertEquals(
            HttpStatusCode.TooManyRequests,
            client.post("/api/v1/auth/forgot-password") {
                contentType(ContentType.Application.Json)
                setBody(ForgotPasswordRequest("+79000000070"))
            }.status,
        )
        val wrongCode = if (code == "000000") "000001" else "000000"
        val unknown = client.post("/api/v1/auth/forgot-password") {
            contentType(ContentType.Application.Json)
            setBody(ForgotPasswordRequest("+79000000099"))
        }.body<ForgotPasswordResponse>()
        assertEquals("Если аккаунт существует, код восстановления отправлен", unknown.message)
        assertNull(unknown.debugCode)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/api/v1/auth/reset-password") {
                contentType(ContentType.Application.Json)
                setBody(ResetPasswordRequest("+79000000070", wrongCode, "recovered-password123"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.NoContent,
            client.post("/api/v1/auth/reset-password") {
                contentType(ContentType.Application.Json)
                setBody(ResetPasswordRequest("+79000000070", code, "recovered-password123"))
            }.status,
        )
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(registered.token) }.status)
        var current = client.login(password = "recovered-password123").body<AuthResponse>()

        val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3, 4)
        val avatar = client.post("/api/v1/users/me/avatar") {
            bearer(current.token)
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append(
                            "file",
                            png,
                            Headers.build {
                                append(HttpHeaders.ContentType, "image/png")
                                append(HttpHeaders.ContentDisposition, "filename=\"avatar.png\"")
                            },
                        )
                    },
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, avatar.status)
        val avatarPath = avatar.body<UserDto>().avatar
        assertTrue(avatarPath.startsWith("/uploads/"))
        assertEquals(HttpStatusCode.OK, client.get(avatarPath).status)
        assertTrue(png.contentEquals(client.get(avatarPath).bodyAsBytes()))

        val admin = client.login("+79000000001", "admin123").body<AuthResponse>()
        val banned = client.patch("/api/v1/admin/users/$userId/status") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(UpdateAccountStatusRequest(true))
        }
        assertEquals(HttpStatusCode.OK, banned.status)
        assertTrue(banned.body<UserDto>().isBanned)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(current.token) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.login(password = "recovered-password123").status)
        assertEquals(
            HttpStatusCode.OK,
            client.patch("/api/v1/admin/users/$userId/status") {
                bearer(admin.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateAccountStatusRequest(false))
            }.status,
        )
        current = client.login(password = "recovered-password123").body<AuthResponse>()
        val otherSession = client.login(password = "recovered-password123").body<AuthResponse>()
        assertEquals(HttpStatusCode.NoContent, client.post("/api/v1/auth/logout-all") { bearer(current.token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(current.token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(otherSession.token) }.status)

        current = client.login(password = "recovered-password123").body<AuthResponse>()
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.delete("/api/v1/users/me") {
                bearer(current.token)
                contentType(ContentType.Application.Json)
                setBody(DeleteAccountRequest("wrong"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/users/me") {
                bearer(current.token)
                contentType(ContentType.Application.Json)
                setBody(DeleteAccountRequest("recovered-password123"))
            }.status,
        )
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(current.token) }.status)
        val stored = client.get("/api/v1/admin/users") { bearer(admin.token) }.body<List<UserDto>>().single { it.id == userId }
        assertFalse(stored.isActive)
        assertTrue(stored.isBanned)
        assertEquals(UserRole.user, stored.role)
        assertNull(stored.email)
        assertEquals("Удалённый", stored.firstName)
        assertEquals(HttpStatusCode.NotFound, client.get(avatarPath).status)
        File(uploadDirectory).deleteRecursively()
    }

    private fun testConfig(uploadDirectory: String) = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-account-management-test-secret-long",
        seedDemoAdmin = true,
        uploadDirectory = uploadDirectory,
        schedulerEnabled = false,
    )

    private suspend fun HttpClient.register(): AuthResponse {
        val response = post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest("+79000000070", "password123", "Аккаунт"))
        }
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private suspend fun HttpClient.login(phone: String = "+79000000070", password: String) =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(phone, password))
        }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}
