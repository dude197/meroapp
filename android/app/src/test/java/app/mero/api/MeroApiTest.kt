package app.mero.api

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class MeroApiTest {
    @Test
    fun recoveryUsesPhoneCodeAndNewPassword() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("""{"message":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.start()
        val api = MeroApi(server.url("/api/v1").toString())
        try {
            api.requestPasswordReset("+79991234567")
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/forgot-password", request.path)
            assertEquals("""{"phone":"+79991234567"}""", request.body.readUtf8())
            api.resetPassword("+79991234567", "012345", "new-pass")
            val reset = server.takeRequest()
            assertEquals("/api/v1/auth/reset-password", reset.path)
            assertEquals("""{"phone":"+79991234567","code":"012345","newPassword":"new-pass"}""", reset.body.readUtf8())
        } finally {
            api.close()
            server.shutdown()
        }
    }


    @Test
    fun loginAndEventsUseBackendContract() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """{
                      "user":{"id":"user-1","firstName":"Иван","lastName":"Иванов","phone":"+79000000001","role":"user"},
                      "token":"jwt-test","expiresIn":604800
                    }""",
                ),
        )
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """[{
                      "id":"event-1","title":"Концерт","lat":55.75,"lng":37.61,"city":"Москва",
                      "startAt":"2026-12-15T18:00:00Z","createdByAdminId":"admin","createdAt":"2026-12-15T10:00:00Z"
                    }]""",
                ),
        )
        server.start()
        val api = MeroApi(server.url("/api/v1").toString().removeSuffix("/"))

        val login = api.login("+79000000001", "admin123")
        assertEquals("jwt-test", login.token)
        assertEquals("Иван", login.user.firstName)
        val events = api.events(login.token)
        assertEquals("event-1", events.single().id)
        assertEquals("/api/v1/auth/login", server.takeRequest().path)
        assertEquals("/api/v1/events", server.takeRequest().path)

        api.close()
        server.shutdown()
    }

    @Test
    fun favoritesNotificationsAndEventChatUseBackendContract() = runTest {
        val server = MockWebServer()
        val responses = listOf(
            """[{"id":"event-1","title":"Концерт","lat":55.75,"lng":37.61,"city":"Москва","startAt":"2026-12-15T18:00:00Z","createdByAdminId":"admin","createdAt":"2026-12-15T10:00:00Z"}]""",
            """{"eventId":"event-1","isFavorite":true}""",
            """[{"id":"notice-1","title":"Скоро событие","body":"Начало через час","isRead":false,"createdAt":"2026-12-15T10:00:00Z"}]""",
            "",
            """[{"id":"message-1","chatId":"chat-1","senderId":"user-1","text":"Привет","createdAt":"2026-12-15T10:00:00Z"}]""",
            """{"id":"message-2","chatId":"chat-1","senderId":"user-1","text":"До встречи","createdAt":"2026-12-15T10:01:00Z"}""",
        )
        responses.forEach { body ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
        }
        server.start()
        val api = MeroApi(server.url("/api/v1").toString().removeSuffix("/"))

        assertEquals("event-1", api.favorites("token").single().id)
        assertEquals(true, api.addFavorite("event-1", "token").isFavorite)
        assertEquals("notice-1", api.notifications("token").single().id)
        api.markNotificationRead("notice-1", "token")
        assertEquals("Привет", api.eventMessages("event-1", "token").single().text)
        assertEquals("До встречи", api.sendEventMessage("event-1", "До встречи", "token").text)

        val paths = List(responses.size) { server.takeRequest().path }
        assertEquals(
            listOf(
                "/api/v1/users/me/favorites",
                "/api/v1/events/event-1/favorite",
                "/api/v1/notifications",
                "/api/v1/notifications/notice-1/read",
                "/api/v1/events/event-1/chat/messages",
                "/api/v1/events/event-1/chat/messages",
            ),
            paths,
        )
        api.close()
        server.shutdown()
    }
}
