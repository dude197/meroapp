package ru.mero.backend

import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

class RateLimitService {
    suspend fun check(key: String, maxRequests: Int, window: Duration) = dbQuery {
        val now = Instant.now()
        val row = ApiRateLimits.selectAll().where { ApiRateLimits.key eq key }.forUpdate().singleOrNull()
        if (row == null) {
            ApiRateLimits.insertIgnore {
                it[ApiRateLimits.key] = key
                it[windowStartedAt] = now
                it[count] = 1
            }
            return@dbQuery
        }
        if (Duration.between(row[ApiRateLimits.windowStartedAt], now) >= window) {
            ApiRateLimits.update({ ApiRateLimits.key eq key }) {
                it[windowStartedAt] = now
                it[count] = 1
            }
            return@dbQuery
        }
        if (row[ApiRateLimits.count] >= maxRequests) {
            throw ApiException(HttpStatusCode.TooManyRequests, "Слишком много запросов. Попробуйте позже")
        }
        ApiRateLimits.update({ ApiRateLimits.key eq key }) { it[count] = row[ApiRateLimits.count] + 1 }
    }

    suspend fun await(key: String, window: Duration) {
        while (true) {
            val waitMillis = dbQuery {
                val now = Instant.now()
                val row = ApiRateLimits.selectAll().where { ApiRateLimits.key eq key }.forUpdate().singleOrNull()
                if (row == null) {
                    val inserted = ApiRateLimits.insertIgnore {
                        it[ApiRateLimits.key] = key
                        it[windowStartedAt] = now
                        it[count] = 1
                    }
                    if (inserted.insertedCount > 0) return@dbQuery 0L
                }
                val current = ApiRateLimits.selectAll().where { ApiRateLimits.key eq key }.single()
                val elapsed = Duration.between(current[ApiRateLimits.windowStartedAt], now).toMillis()
                if (elapsed >= window.toMillis()) {
                    ApiRateLimits.update({ ApiRateLimits.key eq key }) { it[windowStartedAt] = now }
                    0L
                } else {
                    window.toMillis() - elapsed
                }
            }
            if (waitMillis <= 0) return
            delay(waitMillis)
        }
    }
}
