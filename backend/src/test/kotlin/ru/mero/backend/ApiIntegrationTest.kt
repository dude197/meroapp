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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ApiIntegrationTest {
    @Test
    fun `complete auth events chats and notifications flow`() = testApplication {
        application {
            module(testConfig())
        }
        val client = createClient {
            install(ContentNegotiation) { json() }
        }

        assertEquals(HttpStatusCode.OK, client.get("/health").status)

        val first = client.register("+79000000010", "Анна")
        val second = client.register("+79000000011", "Иван")
        val third = client.register("+79000000012", "Мария")
        assertEquals(UserRole.user, first.user.role)
        assertFalse(first.token.isBlank())

        assertEquals(
            HttpStatusCode.Conflict,
            client.registerResponse("+79000000010", "Дубликат").status,
        )
        assertEquals(HttpStatusCode.Unauthorized, client.login("+79000000010", "wrong-password").status)

        val updated = client.put("/api/v1/users/me") {
            bearer(first.token)
            contentType(ContentType.Application.Json)
            setBody(UpdateUserRequest(firstName = "Анна", city = "Москва", bio = "Люблю концерты"))
        }
        assertEquals(HttpStatusCode.OK, updated.status)
        assertEquals("Москва", updated.body<UserDto>().city)

        val eventRequest = EventRequest(
            title = "Вечерняя настольная игра",
            description = "Знакомимся и играем",
            emoji = "games",
            tag = "Игры",
            lat = 55.751244,
            lng = 37.618423,
            address = "Москва, Красная площадь, 1",
            city = "Москва",
            startAt = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
            endAt = Instant.now().plus(1, ChronoUnit.DAYS).plus(3, ChronoUnit.HOURS).toString(),
            maxParticipants = 2,
            ageMin = 18,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/events") {
                bearer(first.token)
                contentType(ContentType.Application.Json)
                setBody(eventRequest)
            }.status,
        )

        val adminLogin = client.login("+79000000001", "admin123")
        assertEquals(HttpStatusCode.OK, adminLogin.status)
        val admin = adminLogin.body<AuthResponse>()
        val createdResponse = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(eventRequest)
        }
        assertEquals(HttpStatusCode.Created, createdResponse.status)
        val event = createdResponse.body<EventDto>()

        val ageRestricted = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(eventRequest.copy(title = "Встреча 21+", ageMin = 21))
        }.body<EventDto>()
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/events/${ageRestricted.id}/join") { bearer(first.token) }.status,
        )
        val finished = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(
                eventRequest.copy(
                    title = "Уже завершилось",
                    startAt = Instant.now().minus(4, ChronoUnit.HOURS).toString(),
                    endAt = Instant.now().minus(1, ChronoUnit.HOURS).toString(),
                    ageMin = 0,
                ),
            )
        }.body<EventDto>()
        assertEquals(
            HttpStatusCode.Conflict,
            client.post("/api/v1/events/${finished.id}/join") { bearer(first.token) }.status,
        )

        val nearby = client.get("/api/v1/events?city=Москва&q=Вечерняя&lat=55.7558&lng=37.6173&radiusKm=5") {
            bearer(first.token)
        }
        assertEquals(HttpStatusCode.OK, nearby.status)
        assertEquals(listOf(event.id), nearby.body<List<EventDto>>().map { it.id })

        val joined = client.post("/api/v1/events/${event.id}/join") { bearer(first.token) }
        assertEquals(HttpStatusCode.OK, joined.status)
        assertEquals(1, joined.body<EventDto>().currentParticipants)
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(second.token) }.status)
        assertEquals(HttpStatusCode.Conflict, client.post("/api/v1/events/${event.id}/join") { bearer(third.token) }.status)

        val eventChatResponse = client.get("/api/v1/events/${event.id}/chat") { bearer(first.token) }
        assertEquals(HttpStatusCode.OK, eventChatResponse.status)
        val eventChat = eventChatResponse.body<EventChatDto>()
        assertEquals(2, eventChat.participantsCount)
        val membersPath = "/api/v1/events/${event.id}/participants"
        val members = client.get(membersPath) { bearer(first.token) }.body<List<ParticipantDto>>()
        assertEquals(setOf(first.user.id, second.user.id), members.map { it.id }.toSet())
        assertEquals(HttpStatusCode.Forbidden, client.get(membersPath) { bearer(third.token) }.status)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/events/${event.id}/chat") { bearer(third.token) }.status,
        )
        val eventMessage = client.post("/api/v1/events/${event.id}/chat/messages") {
            bearer(first.token)
            contentType(ContentType.Application.Json)
            setBody(SendMessageRequest("Встречаемся у входа"))
        }
        assertEquals(HttpStatusCode.Created, eventMessage.status)
        suspend fun previews(token: String) = client.get("/api/v1/events/chat-previews") { bearer(token) }
            .body<List<EventChatPreviewDto>>()
        val preview = previews(second.token).single()
        assertEquals(event.id, preview.eventId)
        assertEquals(first.user.id, preview.senderId)
        assertEquals("Встречаемся у входа", preview.text)
        assertEquals(1, preview.unread)
        assertEquals(1, previews(second.token).single().unread)
        assertEquals(0, previews(first.token).single().unread)
        assertTrue(previews(third.token).isEmpty())
        val eventMessages = client.get("/api/v1/events/${event.id}/chat/messages") { bearer(second.token) }
        assertEquals("Встречаемся у входа", eventMessages.body<List<MessageDto>>().single().text)
        assertEquals(0, previews(second.token).single().unread)
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/events/${event.id}/chat") { bearer(admin.token) }.status)
        assertTrue(client.get("/api/v1/chats") { bearer(first.token) }.body<List<ChatDto>>().isEmpty())

        val myEvents = client.get("/api/v1/users/me/events") { bearer(first.token) }
        assertEquals(HttpStatusCode.OK, myEvents.status)
        assertEquals(event.id, myEvents.body<List<EventDto>>().single().id)

        val notifications = client.get("/api/v1/notifications") { bearer(first.token) }
        assertEquals(HttpStatusCode.OK, notifications.status)
        val notification = notifications.body<List<NotificationDto>>().single()
        assertFalse(notification.isRead)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/v1/notifications/${notification.id}/read") { bearer(first.token) }.status)
        assertTrue(client.get("/api/v1/notifications") { bearer(first.token) }.body<List<NotificationDto>>().single().isRead)

        val chatResponse = client.post("/api/v1/chats") {
            bearer(first.token)
            contentType(ContentType.Application.Json)
            setBody(CreateChatRequest(second.user.id))
        }
        assertEquals(HttpStatusCode.Created, chatResponse.status)
        val chat = chatResponse.body<ChatDto>()
        val messageResponse = client.post("/api/v1/chats/${chat.id}/messages") {
            bearer(first.token)
            contentType(ContentType.Application.Json)
            setBody(SendMessageRequest("Привет! Идёшь завтра?"))
        }
        assertEquals(HttpStatusCode.Created, messageResponse.status)
        assertNotNull(messageResponse.body<MessageDto>().id)

        val secondChats = client.get("/api/v1/chats") { bearer(second.token) }.body<List<ChatDto>>()
        assertEquals(1, secondChats.single().unread)
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/api/v1/chats/${chat.id}/messages") { bearer(third.token) }.status,
        )
        val messages = client.get("/api/v1/chats/${chat.id}/messages") { bearer(second.token) }
        assertEquals(HttpStatusCode.OK, messages.status)
        assertEquals("Привет! Идёшь завтра?", messages.body<List<MessageDto>>().single().text)
        assertEquals(0, client.get("/api/v1/chats") { bearer(second.token) }.body<List<ChatDto>>().single().unread)

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/events/${event.id}/join") { bearer(first.token) }.status)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/events/${event.id}/chat") { bearer(first.token) }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/chats/${eventChat.id}/messages") { bearer(first.token) }.status,
        )
        assertTrue(client.get("/api/v1/users/me/events") { bearer(first.token) }.body<List<EventDto>>().isEmpty())
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/events/${event.id}/join") { bearer(third.token) }.status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/v1/events/${event.id}/join") { bearer(third.token) }.status)
        val rejoined = client.post("/api/v1/events/${event.id}/join") { bearer(first.token) }
        assertEquals(HttpStatusCode.OK, rejoined.status)
        assertEquals(2, rejoined.body<EventDto>().currentParticipants)
        assertEquals(1, client.get("/api/v1/users/me") { bearer(first.token) }.body<UserDto>().meetings)

        assertEquals(HttpStatusCode.NoContent, client.post("/api/v1/auth/logout") { bearer(first.token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me") { bearer(first.token) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/users/me").status)
    }

    @Test
    fun `request validation returns useful status codes`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }

        assertEquals(HttpStatusCode.BadRequest, client.registerResponse("123", "Анна").status)
        val user = client.register("+79000000020", "Анна")
        val other = client.register("+79000000021", "Олег")
        assertEquals(
            HttpStatusCode.OK,
            client.put("/api/v1/users/me") {
                bearer(user.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateUserRequest(email = "anna@example.com"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.put("/api/v1/users/me") {
                bearer(other.token)
                contentType(ContentType.Application.Json)
                setBody(UpdateUserRequest(email = "ANNA@example.com"))
            }.status,
        )
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/events/not-a-uuid") { bearer(user.token) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/events?hot=perhaps") { bearer(user.token) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/events?lat=unknown") { bearer(user.token) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/events?limit=0") { bearer(user.token) }.status)
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("/api/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("{invalid")
            }.status,
        )
    }

    @Test
    fun `concurrent joins cannot exceed event capacity`() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val first = client.register("+79000000030", "Первый")
        val second = client.register("+79000000031", "Второй")
        val admin = client.login("+79000000001", "admin123").body<AuthResponse>()
        val created = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(
                EventRequest(
                    title = "Одно свободное место",
                    lat = 55.7558,
                    lng = 37.6173,
                    city = "Москва",
                    startAt = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
                    maxParticipants = 1,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val eventId = created.body<EventDto>().id

        val statuses = coroutineScope {
            listOf(first, second).map { member ->
                async {
                    client.post("/api/v1/events/$eventId/join") { bearer(member.token) }.status
                }
            }.awaitAll()
        }
        assertEquals(1, statuses.count { it == HttpStatusCode.OK })
        assertEquals(1, statuses.count { it == HttpStatusCode.Conflict })
        assertEquals(1, client.get("/api/v1/events/$eventId") { bearer(admin.token) }.body<EventDto>().currentParticipants)
    }

    @Test
    fun concurrentEventChatMessages() = testApplication {
        application { module(testConfig()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        val admin = client.login("+79000000001", "admin123").body<AuthResponse>()
        val members = (1..5).map { client.register("+7900000004$it", "Участник $it") }
        val event = client.post("/api/v1/events") {
            bearer(admin.token)
            contentType(ContentType.Application.Json)
            setBody(
                EventRequest(
                    title = "Одновременная отправка",
                    lat = 55.75, lng = 37.61, city = "Москва",
                    startAt = Instant.now().plus(1, ChronoUnit.DAYS).toString(),
                    maxParticipants = members.size,
                ),
            )
        }.body<EventDto>()
        val path = "/api/v1/events/${event.id}"
        members.forEach { member ->
            assertEquals(HttpStatusCode.OK, client.post("$path/join") { bearer(member.token) }.status)
        }

        // Include concurrent first access, before anyone has opened the conversation.
        val messages = "$path/chat/messages"
        val expected = mutableMapOf<String, Pair<String, String>>()
        repeat(10) { round ->
            val sent = coroutineScope {
                val start = CompletableDeferred<Unit>()
                val jobs = members.mapIndexed { index, member ->
                    async(start = CoroutineStart.UNDISPATCHED) {
                        val text = "Раунд $round, автор $index"
                        start.await()
                        val response = client.post(messages) {
                            bearer(member.token)
                            contentType(ContentType.Application.Json)
                            setBody(SendMessageRequest(text))
                        }
                        assertEquals(HttpStatusCode.Created, response.status)
                        val message = response.body<MessageDto>()
                        assertEquals(member.user.id, message.senderId)
                        assertEquals(text, message.text)
                        message
                    }
                }
                start.complete(Unit)
                jobs.awaitAll()
            }
            sent.forEach { expected[it.id] = it.senderId to it.text }
            assertEquals((round + 1) * members.size, expected.size)
            val histories = coroutineScope {
                members.map { member ->
                    async { client.get(messages) { bearer(member.token) }.body<List<MessageDto>>() }
                }.awaitAll()
            }
            histories.forEach { history ->
                assertEquals(expected.size, history.size)
                assertEquals(expected, history.associate { it.id to (it.senderId to it.text) })
                assertEquals(histories.first().map { it.id }, history.map { it.id })
            }
        }
    }

    private fun testConfig() = AppConfig(
        databaseUrl = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        jwtSecret = "mero-test-secret-that-is-long-enough-for-hmac",
        seedDemoAdmin = true,
        schedulerEnabled = false,
    )

    private suspend fun HttpClient.register(phone: String, firstName: String): AuthResponse {
        val response = registerResponse(phone, firstName)
        assertEquals(HttpStatusCode.Created, response.status)
        return response.body()
    }

    private suspend fun HttpClient.registerResponse(phone: String, firstName: String) =
        post("/api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                RegisterRequest(
                    phone = phone,
                    password = "password123",
                    firstName = firstName,
                    lastName = "Тест",
                    city = "Москва",
                    age = 20,
                ),
            )
        }

    private suspend fun HttpClient.login(phone: String, password: String) =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(phone, password))
        }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}
