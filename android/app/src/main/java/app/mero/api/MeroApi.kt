package app.mero.api

import app.mero.BuildConfig
import app.mero.model.AuthResponse
import app.mero.model.ErrorResponse
import app.mero.model.Event
import app.mero.model.FavoriteStatus
import app.mero.model.LoginRequest
import app.mero.model.AppNotification
import app.mero.model.Message
import app.mero.model.ChatPreview
import app.mero.model.RegisterRequest
import app.mero.model.SendMessageRequest
import app.mero.model.User
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class ApiException(val statusCode: Int, message: String) : Exception(message)

class MeroApi(private val baseUrl: String = BuildConfig.API_BASE_URL) {
    private val client = HttpClient(OkHttp) {
        install(HttpTimeout) {
            requestTimeoutMillis = 90_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 90_000
        }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    suspend fun login(phone: String, password: String): AuthResponse = post(
        "/auth/login",
        LoginRequest(phone, password),
    )

    suspend fun requestPasswordReset(phone: String) {
        post<Map<String, String>, Unit>("/auth/forgot-password", mapOf("phone" to phone))
    }

    suspend fun resetPassword(phone: String, code: String, newPassword: String) {
        post<Map<String, String>, Unit>(
            "/auth/reset-password",
            mapOf("phone" to phone, "code" to code, "newPassword" to newPassword),
        )
    }

    suspend fun register(
        phone: String,
        password: String,
        firstName: String,
        lastName: String,
        city: String?,
        age: Int?,
        consentVersion: String? = null,
    ): AuthResponse = post(
        "/auth/register",
        RegisterRequest(phone, password, firstName, lastName, city, age, consentVersion),
    )

    suspend fun events(token: String): List<Event> = client.get("$baseUrl/events") {
        bearer(token)
    }.parse()

    suspend fun timepadEvents(token: String): List<Event> = client.get("$baseUrl/external/timepad/events") {
        bearer(token)
    }.parse()

    suspend fun join(eventId: String, token: String): Event = client.post("$baseUrl/events/$eventId/join") {
        bearer(token)
    }.parse()

    suspend fun leave(eventId: String, token: String) {
        client.delete("$baseUrl/events/$eventId/join") { bearer(token) }.parse<Unit>()
    }

    suspend fun myEvents(token: String): List<Event> = client.get("$baseUrl/users/me/events") {
        bearer(token)
    }.parse()

    suspend fun favorites(token: String): List<Event> = client.get("$baseUrl/users/me/favorites") {
        bearer(token)
    }.parse()

    suspend fun addFavorite(eventId: String, token: String): FavoriteStatus =
        client.post("$baseUrl/events/$eventId/favorite") { bearer(token) }.parse()

    suspend fun removeFavorite(eventId: String, token: String): FavoriteStatus =
        client.delete("$baseUrl/events/$eventId/favorite") { bearer(token) }.parse()

    suspend fun notifications(token: String): List<AppNotification> = client.get("$baseUrl/notifications") {
        bearer(token)
    }.parse()

    suspend fun markNotificationRead(notificationId: String, token: String) {
        client.post("$baseUrl/notifications/$notificationId/read") { bearer(token) }.parse<Unit>()
    }

    suspend fun participants(eventId: String, token: String): List<app.mero.model.Participant> =
        client.get("$baseUrl/events/$eventId/participants") { bearer(token) }.parse()

    suspend fun chatPreviews(token: String): List<ChatPreview> =
        client.get("$baseUrl/events/chat-previews") { bearer(token) }.parse()

    suspend fun eventMessages(eventId: String, token: String): List<Message> =
        client.get("$baseUrl/events/$eventId/chat/messages") { bearer(token) }.parse()

    suspend fun sendEventMessage(eventId: String, text: String, token: String): Message =
        client.post("$baseUrl/events/$eventId/chat/messages") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(SendMessageRequest(text))
        }.parse()

    suspend fun logout(token: String) {
        client.post("$baseUrl/auth/logout") { bearer(token) }.parse<Unit>()
    }

    private suspend inline fun <reified T, reified R> post(path: String, body: T): R =
        client.post("$baseUrl$path") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }.parse()

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header("Authorization", "Bearer $token")
    }

    private suspend inline fun <reified T> HttpResponse.parse(): T {
        if (!status.isSuccess()) {
            val message = try {
                body<ErrorResponse>().message
            } catch (_: Exception) {
                "Ошибка сервера (${status.value})"
            }
            throw ApiException(status.value, message)
        }
        return body()
    }

    suspend fun adminUsers(token: String): List<User> =
        client.get("$baseUrl/admin/users") { bearer(token) }.parse()

    suspend fun adminEvents(token: String): List<Event> =
        client.get("$baseUrl/admin/events") { bearer(token) }.parse()

    suspend fun setBanned(token: String, id: String, banned: Boolean): User =
        client.patch("$baseUrl/admin/users/$id/status") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(mapOf("isBanned" to banned))
        }.parse()

    suspend fun moderateEvent(token: String, id: String, status: String): Event =
        client.patch("$baseUrl/admin/events/$id/moderation") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(mapOf("status" to status))
        }.parse()

    suspend fun createEvent(token: String, event: app.mero.model.NewEvent): Event =
        client.post("$baseUrl/events") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(event)
        }.parse()

    suspend fun deleteAccount(token: String, password: String) {
        client.delete("$baseUrl/users/me") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(mapOf("password" to password))
        }.parse<Unit>()
    }

    suspend fun report(token: String, messageId: String, reason: String) {
        client.post("$baseUrl/reports") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(mapOf("onMessageId" to messageId, "reason" to reason))
        }.parse<Unit>()
    }

    suspend fun reports(token: String): List<app.mero.model.Report> =
        client.get("$baseUrl/admin/reports?isResolved=false") { bearer(token) }.parse()

    suspend fun resolve(token: String, report: app.mero.model.Report, hide: Boolean) {
        if (hide) {
            val msg = requireNotNull(report.message)
            client.patch("$baseUrl/chats/${msg.chatId}/messages/${msg.id}/moderation") {
                bearer(token)
                contentType(ContentType.Application.Json)
                setBody(mapOf("reason" to "Нарушение правил Mero"))
            }.parse<Unit>()
        }
        client.patch("$baseUrl/admin/reports/${report.id}") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody(mapOf("isResolved" to true))
        }.parse<Unit>()
    }

    fun close() = client.close()
}
