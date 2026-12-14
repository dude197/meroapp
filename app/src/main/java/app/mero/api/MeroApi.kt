package app.mero.api

import app.mero.BuildConfig
import app.mero.model.AuthResponse
import app.mero.model.ErrorResponse
import app.mero.model.Event
import app.mero.model.LoginRequest
import app.mero.model.RegisterRequest
import app.mero.model.User
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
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
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    suspend fun login(phone: String, password: String): AuthResponse = post(
        "/auth/login",
        LoginRequest(phone, password),
    )

    suspend fun register(
        phone: String,
        password: String,
        firstName: String,
        lastName: String,
        city: String?,
        age: Int?,
    ): AuthResponse = post(
        "/auth/register",
        RegisterRequest(phone, password, firstName, lastName, city, age),
    )

    suspend fun events(token: String): List<Event> = client.get("$baseUrl/events") {
        bearer(token)
    }.parse()

    suspend fun join(eventId: String, token: String): Event = client.post("$baseUrl/events/$eventId/join") {
        bearer(token)
    }.parse()

    suspend fun leave(eventId: String, token: String) {
        client.delete("$baseUrl/events/$eventId/join") { bearer(token) }.parse<Unit>()
    }

    suspend fun logout(token: String) {
        client.post("$baseUrl/auth/logout") { bearer(token) }.parse<Unit>()
    }

    private suspend inline fun <reified T> post(path: String, body: T): AuthResponse =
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

    fun close() = client.close()
}
