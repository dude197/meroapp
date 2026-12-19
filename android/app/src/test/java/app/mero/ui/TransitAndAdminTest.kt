package app.mero.ui

import app.mero.api.MeroApi
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TransitAndAdminTest {
    @Test fun reportAndDeleteUseAuthenticatedEndpoints() = runBlocking {
        val server = MockWebServer()
        server.start()
        val api = MeroApi(server.url("/api/v1").toString())
        try {
            fun reply(json: String = "{}") {
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(json))
            }
            fun request(path: String, method: String): String {
                val req = server.takeRequest()
                assertEquals("/api/v1/$path", req.path)
                assertEquals(method, req.method)
                assertEquals("Bearer test", req.getHeader("Authorization"))
                return req.body.readUtf8()
            }
            reply()
            api.report("test", "msg", "spam")
            assertTrue(request("reports", "POST").contains("\"onMessageId\":\"msg\""))
            reply("""[{"id":"r","reason":"spam","message":{"id":"msg","chatId":"chat","senderId":"s","text":"test","createdAt":""}}]""")
            val report = api.reports("test").single()
            request("admin/reports?isResolved=false", "GET")
            reply()
            reply()
            api.resolve("test", report, true)
            request("chats/chat/messages/msg/moderation", "PATCH")
            assertEquals("""{"isResolved":true}""", request("admin/reports/r", "PATCH"))
            server.enqueue(MockResponse().setResponseCode(204))
            api.deleteAccount("test", "dummy")
            assertEquals("""{"password":"dummy"}""", request("users/me", "DELETE"))
        } finally {
            api.close()
            server.shutdown()
        }
    }

    @Test fun stationsStayInMoscowRegion() {
        val stations = File("src/main/assets/moscow-stations.tsv").readLines().map { it.split('\t') }
        assertEquals(stations.size, stations.distinct().size)
        assertEquals(setOf("M", "D1", "D2", "D3", "D4"), stations.map { it.first() }.toSet())
        stations.forEach { (_, lat, lon, name) ->
            assertTrue(name.isNotBlank())
            assertTrue(lat.toDouble() in 55.37..56.06)
            assertTrue(lon.toDouble() in 36.95..38.4)
        }
        assertTrue(stations.any { it[0] == "D4" && it[3] == "Чухлинка" && it[2].toDouble() in 37.75..37.78 })
        assertTrue(stations.any { it[0] == "M" && it[3].equals("Охотный ряд", ignoreCase = true) })
    }

    @Test fun adminActionsUseAuthenticatedApi() = runBlocking {
        assertFalse("user" in adminRoles)
        assertTrue("admin" in adminRoles)
        val server = MockWebServer()
        server.start()
        val api = MeroApi(server.url("/api/v1").toString())
        try {
            fun reply(json: String) {
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(json))
            }
            reply("""{"id":"u","firstName":"Test","phone":"","isBanned":true}""")
            assertTrue(api.setBanned("test", "u", true).isBanned)
            val user = server.takeRequest()
            assertEquals("PATCH", user.method)
            assertEquals("/api/v1/admin/users/u/status", user.path)
            assertEquals("Bearer test", user.getHeader("Authorization"))
            assertEquals("""{"isBanned":true}""", user.body.readUtf8())
            reply("""{"id":"e","title":"Test","city":"Test","lat":55.0,"lng":37.0,"startAt":"","createdByAdminId":"u","createdAt":"","moderationStatus":"rejected"}""")
            assertEquals("rejected", api.moderateEvent("test", "e", "rejected").moderationStatus)
            val event = server.takeRequest()
            assertEquals("/api/v1/admin/events/e/moderation", event.path)
            assertEquals("Bearer test", event.getHeader("Authorization"))
            assertEquals("""{"status":"rejected"}""", event.body.readUtf8())
        } finally {
            api.close()
            server.shutdown()
        }
    }
}
