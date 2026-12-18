package app.mero.data

import app.mero.model.Event
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TimepadCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = Instant.parse("2026-12-18T10:00:00Z")
    private val event = Event(
        id = "tp_123", title = "Выставка", lat = 55.0, lng = 37.0, city = "Москва",
        startAt = now.toString(), createdAt = now.toString(), createdByAdminId = "timepad",
    )

    @Test
    fun restartKeepsOnlyPublicEventsAndExpiresStaleData() = runTest {
        val file = folder.newFile()
        val timestamp = now.toEpochMilli()
        TimepadCache(file).save(TimepadSnapshot(timestamp, listOf(
            event, event.copy(id = "local", title = "Private"),
            event.copy(id = "tp_old", endAt = now.minusSeconds(1).toString()),
        )))
        assertFalse(file.readText().contains("Private"))
        val restarted = TimepadCache(file)
        val snapshot = requireNotNull(restarted.read(timestamp))
        assertEquals(listOf(event), snapshot.events)
        assertTrue(snapshot.fresh(timestamp + 1799999))
        assertFalse(snapshot.fresh(timestamp + 1800000))
        assertNotNull(restarted.read(timestamp + 3600000))
        assertNull(restarted.read(timestamp + 86400000))
    }

    @Test
    fun liveAndRestoredFeedsExcludeFinishedEventsEqually() = runTest {
        val timestamp = now.toEpochMilli()
        val snapshot = TimepadSnapshot(timestamp, listOf(
            event, event.copy(id = "tp_closed", endAt = now.toString()),
            event.copy(id = "tp_cancelled", status = "cancelled"),
        ))
        val cache = TimepadCache(folder.newFile())
        cache.save(snapshot)
        assertEquals(listOf(event), snapshot.activeAt(timestamp).events)
        assertEquals(snapshot.activeAt(timestamp), cache.read(timestamp))
    }

    @Test
    fun damagedFileDoesNotPreventRefresh() = runTest {
        val file = folder.newFile()
        file.writeText("{")
        assertNull(TimepadCache(file).read(now.toEpochMilli()))
    }
}
