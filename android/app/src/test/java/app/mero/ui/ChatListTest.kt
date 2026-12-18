package app.mero.ui

import app.mero.model.ChatPreview
import app.mero.model.Event
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatListTest {
    private val now = Instant.parse("2026-12-19T10:00:00Z")
    private val first = Event("a", "Музей", lat = 55.0, lng = 37.0, city = "Москва",
        startAt = now.plusSeconds(600).toString(), createdAt = now.toString(), createdByAdminId = "admin")
    private val second = first.copy(id = "b", title = "Встреча")
    private val past = first.copy(id = "c", status = "finished")
    private val events = listOf(first, second, past)
    private val message = ChatPreview("b", "id", "Анна", "Я у входа", now.toString(), 2)
    private val previews = mapOf("b" to message, "a" to message.copy(eventId = "a", unread = 0,
        senderName = null, text = "Добрый день", createdAt = now.minusSeconds(30).toString()))

    @Test
    fun latestFirstAndFilters() {
        assertEquals(listOf(second, first), inboxEvents(events, previews, InboxTab.All, "", now))
        assertEquals(listOf(second), inboxEvents(events, previews, InboxTab.Unread, "", now))
        assertEquals(listOf(past), inboxEvents(events, previews, InboxTab.Archive, "", now))
    }

    @Test
    fun searchMatchesTitleAuthorAndMessage() {
        for (q in listOf(" ВСТРЕЧА ", "анна", "входа")) {
            assertEquals(listOf(second), inboxEvents(events, previews, InboxTab.All, q, now))
        }
    }

    @Test
    fun localDayControlsTimeLabel() {
        val zone = ZoneId.of("Europe/Moscow")
        assertEquals("13:00", inboxTime(now.toString(), now, zone))
        assertEquals("Вчера", inboxTime("2026-12-18T20:59:00Z", now, zone))
        assertEquals("00:00", inboxTime("2026-12-18T21:00:00Z", now, zone))
        assertEquals("16.12", inboxTime("2026-12-16T18:00:00Z", now, zone))
    }
}
