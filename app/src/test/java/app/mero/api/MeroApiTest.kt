package app.mero.api

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class MeroApiTest {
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
}
