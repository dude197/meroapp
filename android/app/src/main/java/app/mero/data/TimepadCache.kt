package app.mero.data

import app.mero.model.Event
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val HALF_HOUR = 30 * 60 * 1000L
private const val DAY = 24 * 60 * 60 * 1000L

@Serializable
internal data class TimepadSnapshot(val savedAt: Long, val events: List<Event>) {
    fun fresh(now: Long) = now - savedAt in 0 until HALF_HOUR

    fun activeAt(now: Long): TimepadSnapshot {
        val instant = Instant.ofEpochMilli(now)
        return copy(events = events.filter { event ->
            event.id.startsWith("tp_") && event.status == "active" &&
                (event.endAt == null || runCatching { Instant.parse(event.endAt).isAfter(instant) }.getOrDefault(false))
        })
    }
}

// Only the public Timepad feed is cached. Account-specific events never go to disk here.
internal class TimepadCache(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    suspend fun read(now: Long): TimepadSnapshot? = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                if (!file.isFile) return@withLock null
                val snapshot = json.decodeFromString<TimepadSnapshot>(file.readText())
                if (now - snapshot.savedAt !in 0 until DAY) return@withLock null
                snapshot.activeAt(now)
            }.getOrNull()
        }
    }

    suspend fun save(snapshot: TimepadSnapshot) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(json.encodeToString(snapshot.copy(events = snapshot.events.filter { it.id.startsWith("tp_") })))
                java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            Unit
        }
    }
}
