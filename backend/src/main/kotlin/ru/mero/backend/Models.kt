package ru.mero.backend

import kotlinx.serialization.Serializable

enum class UserRole { user, moderator, admin, superAdmin }
enum class EventStatus { draft, active, cancelled, finished }
enum class Gender { male, female, other, preferNotToSay }
enum class ReportReason { spam, inappropriate, fake, other }
enum class ModerationStatus { approved, rejected }

@Serializable
data class UserDto(
    val id: String,
    val firstName: String,
    val lastName: String,
    val phone: String,
    val email: String? = null,
    val avatar: String = "user-male-circle--v2",
    val city: String? = null,
    val bio: String? = null,
    val age: Int? = null,
    val gender: Gender? = null,
    val rating: Double = 0.0,
    val meetings: Int = 0,
    val friends: Int = 0,
    val isVisible: Boolean = true,
    val role: UserRole = UserRole.user,
    val isActive: Boolean = true,
    val isBanned: Boolean = false,
)

@Serializable
data class RegisterRequest(
    val phone: String,
    val password: String,
    val firstName: String,
    val lastName: String = "",
    val city: String? = null,
    val age: Int? = null,
    val avatar: String = "user-male-circle--v2",
    val consentVersion: String? = null,
)

@Serializable
data class LoginRequest(val phone: String, val password: String)

@Serializable
data class AuthResponse(val user: UserDto, val token: String, val expiresIn: Long)

@Serializable
data class UpdateUserRequest(
    val firstName: String? = null,
    val lastName: String? = null,
    val email: String? = null,
    val avatar: String? = null,
    val city: String? = null,
    val bio: String? = null,
    val age: Int? = null,
    val clearAge: Boolean = false,
    val gender: Gender? = null,
    val isVisible: Boolean? = null,
)

@Serializable
data class UpdateRoleRequest(val role: UserRole)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class ForgotPasswordRequest(val phone: String)

@Serializable
data class ForgotPasswordResponse(val message: String, val debugCode: String? = null)

@Serializable
data class ResetPasswordRequest(val phone: String, val code: String, val newPassword: String)

@Serializable
data class UpdateAccountStatusRequest(val isBanned: Boolean)

@Serializable
data class DeleteAccountRequest(val password: String)

@Serializable
data class FavoriteStatusResponse(val eventId: String, val isFavorite: Boolean)

@Serializable
data class ReviewRequest(val rating: Int, val comment: String? = null)

@Serializable
data class ReviewDto(
    val id: String,
    val eventId: String,
    val userId: String,
    val userName: String,
    val rating: Int,
    val comment: String?,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class CreateReportRequest(
    val reason: ReportReason,
    val onUserId: String? = null,
    val onEventId: String? = null,
    val onMessageId: String? = null,
    val comment: String? = null,
)

@Serializable
data class UpdateReportRequest(val isResolved: Boolean)

@Serializable
data class ReportDto(
    val id: String,
    val fromUserId: String,
    val onUserId: String?,
    val onEventId: String?,
    val onMessageId: String?,
    val reason: ReportReason,
    val comment: String?,
    val isResolved: Boolean,
    val resolvedByAdminId: String?,
    val createdAt: String,
    val resolvedAt: String?,
    val message: MessageDto? = null,
)

@Serializable
data class WaitlistStatusDto(val eventId: String, val position: Int)

@Serializable
data class ModerateEventRequest(val status: ModerationStatus, val comment: String? = null)

@Serializable
data class ModerateMessageRequest(val reason: String? = null)

@Serializable
data class EventRequest(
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
    val status: EventStatus = EventStatus.active,
    val isHot: Boolean = false,
    val priority: Int = 0,
    val maxParticipants: Int = 0,
    val ageMin: Int = 0,
)

@Serializable
data class EventDto(
    val id: String,
    val title: String,
    val description: String?,
    val emoji: String,
    val tag: String,
    val lat: Double,
    val lng: Double,
    val address: String?,
    val city: String,
    val startAt: String,
    val endAt: String?,
    val isFree: Boolean,
    val price: Double?,
    val photoUrl: String?,
    val status: EventStatus,
    val isHot: Boolean,
    val priority: Int,
    val maxParticipants: Int,
    val currentParticipants: Int,
    val ageMin: Int,
    val createdByAdminId: String,
    val createdAt: String,
    val moderationStatus: ModerationStatus = ModerationStatus.approved,
    val moderationComment: String? = null,
    val moderatedBy: String? = null,
    val moderatedAt: String? = null,
    val externalUrl: String? = null,
)

@Serializable
data class ParticipantDto(val id: String, val name: String, val avatar: String)

@Serializable
data class CreateChatRequest(val userId: String)

@Serializable
data class SendMessageRequest(val text: String)

@Serializable
data class MessageDto(
    val id: String,
    val chatId: String,
    val senderId: String,
    val text: String,
    val createdAt: String,
    val isHidden: Boolean = false,
    val moderatedAt: String? = null,
)

@Serializable
data class ChatDto(
    val id: String,
    val user: UserDto,
    val lastMessage: MessageDto?,
    val unread: Int,
    val createdAt: String,
)

@Serializable
data class EventChatDto(
    val id: String,
    val eventId: String,
    val title: String,
    val participantsCount: Int,
    val createdAt: String,
)

@Serializable
data class NotificationDto(
    val id: String,
    val title: String,
    val body: String,
    val eventId: String? = null,
    val isRead: Boolean,
    val createdAt: String,
)

@Serializable
data class UnreadCountResponse(val count: Int)

@Serializable
data class ErrorResponse(val error: String, val message: String = error)

@Serializable
data class EventChatPreviewDto(
    val eventId: String,
    val senderId: String,
    val senderName: String?,
    val text: String,
    val createdAt: String,
    val unread: Int,
)
