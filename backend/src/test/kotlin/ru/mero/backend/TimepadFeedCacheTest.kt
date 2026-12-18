package ru.mero.backend

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TimepadFeedCacheTest {
    @Test
    fun concurrentAndRepeatedReadsOnlySpendOneRefreshUntilExpiry() = runBlocking {
        var clock = Instant.EPOCH
        val cache = TimepadFeedCache { clock }
        var loads = 0
        suspend fun read() = cache.get {
            loads++
            yield()
            emptyList()
        }
        List(8) { async { read() } }.awaitAll()
        clock = clock.plusSeconds(1799)
        read()
        assertEquals(1, loads)
        clock = clock.plusSeconds(1)
        read()
        assertEquals(2, loads)
    }

    @Test
    fun failedRefreshCanBeRetried() = runBlocking {
        val cache = TimepadFeedCache()
        assertFailsWith<IllegalStateException> { cache.get { error("Unavailable") } }
        assertEquals(emptyList(), cache.get { emptyList() })
    }
}
