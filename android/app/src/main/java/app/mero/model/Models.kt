package app.mero.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Serializable
data class User(
    val id: String,
    val firstName: String,
    val lastName: String = "",
    val phone: String,
    val email: String? = null,
    val avatar: String = "user-male-circle--v2",
    val city: String? = null,
    val bio: String? = null,
    val age: Int? = null,
    val rating: Double = 0.0,
    val meetings: Int = 0,
    val friends: Int = 0,
    val isVisible: Boolean = true,
    val role: String = "user",
    val isActive: Boolean = true,
    val isBanned: Boolean = false,
)

@Serializable
data class AuthResponse(val user: User, val token: String, val expiresIn: Long)

@Serializable
data class NewEvent(
    val title: String, val description: String, val city: String, val address: String,
    val lat: Double, val lng: Double, val startAt: String, val isFree: Boolean, val price: Double?,
)

@Serializable
data class Event(
    val id: String,
    val title: String,
    val description: String? = null,
    val emoji: String = "event",
    val tag: String = "Событие",
    val lat: Double,
    val lng: Double,
    val address: String? = null,
    val city: String,
    val startAt: String,
    val endAt: String? = null,
    val isFree: Boolean = true,
    val price: Double? = null,
    val photoUrl: String? = null,
    val status: String = "active",
    val isHot: Boolean = false,
    val priority: Int = 0,
    val maxParticipants: Int = 0,
    val currentParticipants: Int = 0,
    val ageMin: Int = 0,
    val createdByAdminId: String,
    val createdAt: String,
    val externalUrl: String? = null,
    val moderationStatus: String = "approved",
) {
    // Parse once per received record, outside the UI sorting and drawing loops.
    @Transient val starts: Instant? = runCatching { Instant.parse(startAt) }.getOrNull()
    @Transient val ends: Instant? = if (endAt == null) starts?.plus(6, ChronoUnit.HOURS)
        else runCatching { Instant.parse(endAt) }.getOrNull()

    val eventZone: ZoneId get() = when {
        id.startsWith("tp_") || city.equals("Москва", true) || city.equals("Московская область", true) -> moscow
        else -> ZoneId.systemDefault()
    }

    fun availableAt(now: Instant): Boolean =
        status == "active" && starts != null && ends != null && ends > starts && ends > now

    // Without a published end the six-hour cutoff is for expiry only.
    fun happeningAt(now: Instant): Boolean =
        endAt != null && availableAt(now) && starts?.isAfter(now) == false

    companion object {
        private val moscow = ZoneId.of("Europe/Moscow")
    }
}

@Serializable
data class LoginRequest(val phone: String, val password: String)

@Serializable
data class RegisterRequest(
    val phone: String,
    val password: String,
    val firstName: String,
    val lastName: String = "",
    val city: String? = null,
    val age: Int? = null,
    val consentVersion: String? = null,
)

@Serializable
data class Report(val id: String, val reason: String, val comment: String? = null,
    val message: Message? = null, val onEventId: String? = null, val onUserId: String? = null)

@Serializable
data class Participant(val id: String, val name: String, val avatar: String)

@Serializable
data class Message(
    val id: String,
    val chatId: String,
    val senderId: String,
    val text: String,
    val createdAt: String,
    val isHidden: Boolean = false,
)

@Serializable
data class AppNotification(
    val id: String,
    val title: String,
    val body: String,
    val eventId: String? = null,
    val isRead: Boolean,
    val createdAt: String,
)

@Serializable
data class FavoriteStatus(val eventId: String, val isFavorite: Boolean)

@Serializable
data class SendMessageRequest(val text: String)

@Serializable
data class ErrorResponse(val error: String, val message: String = error)

@Serializable
data class ChatPreview(
    val eventId: String,
    val senderId: String,
    val senderName: String? = null,
    val text: String,
    val createdAt: String,
    val unread: Int,
)
