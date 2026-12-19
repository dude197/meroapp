package ru.mero.backend

import at.favre.lib.crypto.bcrypt.BCrypt
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.ReferenceOption
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.Transaction
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.javatime.timestamp
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.update
import org.flywaydb.core.Flyway
import java.time.Instant
import java.util.UUID

object Users : Table("users") {
    val id = uuid("id")
    val phone = varchar("phone", 20).uniqueIndex()
    val consentVersion = varchar("consent_version", 24).nullable()
    val consentAt = timestamp("consent_at").nullable()
    val passwordHash = varchar("password_hash", 100)
    val firstName = varchar("first_name", 100)
    val lastName = varchar("last_name", 100).default("")
    val email = varchar("email", 255).nullable().uniqueIndex()
    val avatar = varchar("avatar", 500).default("user-male-circle--v2")
    val city = varchar("city", 100).nullable()
    val bio = text("bio").nullable()
    val age = integer("age").nullable()
    val gender = varchar("gender", 20).nullable()
    val rating = double("rating").default(0.0)
    val meetings = integer("meetings").default(0)
    val friends = integer("friends").default(0)
    val isVisible = bool("is_visible").default(true)
    val role = varchar("role", 20).default(UserRole.user.name)
    val isActive = bool("is_active").default(true)
    val isBanned = bool("is_banned").default(false)
    val createdAt = timestamp("created_at")
    val updatedAt = timestamp("updated_at")
    override val primaryKey = PrimaryKey(id)
}

object AuthSessions : Table("auth_sessions") {
    val id = uuid("id")
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val expiresAt = timestamp("expires_at")
    val revokedAt = timestamp("revoked_at").nullable()
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(id)
}

object LoginAttempts : Table("login_attempts") {
    val phone = varchar("phone", 20)
    val count = integer("count").default(0)
    val lockedUntil = timestamp("locked_until").nullable()
    override val primaryKey = PrimaryKey(phone)
}

object ApiRateLimits : Table("api_rate_limits") {
    val key = varchar("rate_key", 200)
    val windowStartedAt = timestamp("window_started_at")
    val count = integer("count").default(0)
    override val primaryKey = PrimaryKey(key)
}

object PasswordResetRequests : Table("password_reset_requests") {
    val id = uuid("id")
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val codeHash = varchar("code_hash", 64)
    val expiresAt = timestamp("expires_at")
    val attempts = integer("attempts").default(0)
    val usedAt = timestamp("used_at").nullable()
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(id)
}

object Events : Table("events") {
    val id = uuid("id")
    val title = varchar("title", 200)
    val description = text("description").nullable()
    val emoji = varchar("emoji", 32).default("event")
    val tag = varchar("tag", 50).default("Событие")
    val lat = double("lat")
    val lng = double("lng")
    val address = varchar("address", 300).nullable()
    val city = varchar("city", 100)
    val startAt = timestamp("start_at")
    val endAt = timestamp("end_at").nullable()
    val maxParticipants = integer("max_participants").default(0)
    val isFree = bool("is_free").default(true)
    val price = decimal("price", 10, 2).nullable()
    val photoUrl = text("photo_url").nullable()
    val status = varchar("status", 20).default(EventStatus.active.name)
    val isHot = bool("is_hot").default(false)
    val priority = integer("priority").default(0)
    val ageMin = integer("age_min").default(0)
    val createdByAdminId = uuid("created_by_admin_id").references(Users.id)
    val createdAt = timestamp("created_at")
    val updatedAt = timestamp("updated_at")
    val moderationStatus = varchar("moderation_status", 20).default(ModerationStatus.approved.name)
    val moderationComment = text("moderation_comment").nullable()
    val moderatedBy = uuid("moderated_by").references(Users.id, onDelete = ReferenceOption.SET_NULL).nullable()
    val moderatedAt = timestamp("moderated_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

object EventParticipants : Table("event_participants") {
    val eventId = uuid("event_id").references(Events.id, onDelete = ReferenceOption.CASCADE)
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val createdAt = timestamp("created_at")
    val leftAt = timestamp("left_at").nullable()
    override val primaryKey = PrimaryKey(eventId, userId)
}

object Conversations : Table("conversations") {
    val id = uuid("id")
    val eventId = uuid("event_id")
        .references(Events.id, onDelete = ReferenceOption.CASCADE)
        .nullable()
        .uniqueIndex()
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(id)
}

object ConversationParticipants : Table("conversation_participants") {
    val conversationId = uuid("conversation_id").references(Conversations.id, onDelete = ReferenceOption.CASCADE)
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val lastReadAt = timestamp("last_read_at").nullable()
    override val primaryKey = PrimaryKey(conversationId, userId)
}

object Messages : Table("messages") {
    val id = uuid("id")
    val conversationId = uuid("conversation_id").references(Conversations.id, onDelete = ReferenceOption.CASCADE)
    val senderId = uuid("sender_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val text = text("text")
    val createdAt = timestamp("created_at")
    val isHidden = bool("is_hidden").default(false)
    val moderationReason = text("moderation_reason").nullable()
    val moderatedBy = uuid("moderated_by").references(Users.id, onDelete = ReferenceOption.SET_NULL).nullable()
    val moderatedAt = timestamp("moderated_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

object Notifications : Table("notifications") {
    val id = uuid("id")
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val title = varchar("title", 200)
    val body = text("body")
    val eventId = uuid("event_id").references(Events.id, onDelete = ReferenceOption.SET_NULL).nullable()
    val isRead = bool("is_read").default(false)
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(id)
}

object Favorites : Table("favorites") {
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val eventId = uuid("event_id").references(Events.id, onDelete = ReferenceOption.CASCADE)
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(userId, eventId)
}

object Reviews : Table("reviews") {
    val id = uuid("id")
    val eventId = uuid("event_id").references(Events.id, onDelete = ReferenceOption.CASCADE)
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val rating = integer("rating")
    val comment = text("comment").nullable()
    val createdAt = timestamp("created_at")
    val updatedAt = timestamp("updated_at")
    override val primaryKey = PrimaryKey(id)
    init { uniqueIndex(eventId, userId) }
}

object Reports : Table("reports") {
    val id = uuid("id")
    val fromUserId = uuid("from_user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val onUserId = uuid("on_user_id").references(Users.id, onDelete = ReferenceOption.CASCADE).nullable()
    val onEventId = uuid("on_event_id").references(Events.id, onDelete = ReferenceOption.CASCADE).nullable()
    val onMessageId = uuid("on_message_id").references(Messages.id, onDelete = ReferenceOption.CASCADE).nullable()
    val reason = varchar("reason", 30)
    val comment = text("comment").nullable()
    val isResolved = bool("is_resolved").default(false)
    val resolvedByAdminId = uuid("resolved_by_admin_id").references(Users.id, onDelete = ReferenceOption.SET_NULL).nullable()
    val createdAt = timestamp("created_at")
    val resolvedAt = timestamp("resolved_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

object WaitlistEntries : Table("waitlist_entries") {
    val eventId = uuid("event_id").references(Events.id, onDelete = ReferenceOption.CASCADE)
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(eventId, userId)
}

object EventReminders : Table("event_reminders") {
    val eventId = uuid("event_id").references(Events.id, onDelete = ReferenceOption.CASCADE)
    val userId = uuid("user_id").references(Users.id, onDelete = ReferenceOption.CASCADE)
    val type = varchar("type", 10)
    val sentAt = timestamp("sent_at")
    override val primaryKey = PrimaryKey(eventId, userId, type)
}

object GeocodingCache : Table("geocoding_cache") {
    val key = varchar("cache_key", 64)
    val address = text("address")
    val city = varchar("city", 100).nullable()
    val lat = double("lat").nullable()
    val lng = double("lng").nullable()
    val updatedAt = timestamp("updated_at")
    override val primaryKey = PrimaryKey(key)
}

class DatabaseFactory(private val config: AppConfig) {
    lateinit var dataSource: HikariDataSource
        private set

    fun init() {
        val hikariConfig = HikariConfig().apply {
            jdbcUrl = config.databaseUrl
            driverClassName = config.databaseDriver
            username = config.databaseUser
            password = config.databasePassword
            maximumPoolSize = if (config.databaseUrl.startsWith("jdbc:h2:mem:")) 2 else 10
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_READ_COMMITTED"
            validate()
        }
        dataSource = HikariDataSource(hikariConfig)
        TransactionManager.defaultDatabase = Database.connect(dataSource)
        Flyway.configure()
            .dataSource(dataSource)
            .baselineOnMigrate(true)
            .baselineVersion("0")
            .validateOnMigrate(false)
            .load()
            .migrate()
        transaction {
            if (config.seedDemoAdmin) seedDemoAdmin()
        }
    }

    private fun seedDemoAdmin() {
        val now = Instant.now()
        val id = UUID.nameUUIDFromBytes("mero-demo-admin".toByteArray())
        Users.insertIgnore {
            it[Users.id] = id
            it[phone] = "+79000000001"
            it[passwordHash] = BCrypt.withDefaults().hashToString(12, "admin123".toCharArray())
            it[firstName] = "Админ"
            it[lastName] = "Mero"
            it[avatar] = "test-account"
            it[city] = "Москва"
            it[role] = UserRole.superAdmin.name
            it[createdAt] = now
            it[updatedAt] = now
        }
        Users.update({ Users.phone eq "+79000000001" }) {
            it[role] = UserRole.superAdmin.name
        }
    }

    fun close() {
        if (::dataSource.isInitialized) dataSource.close()
    }
}

suspend fun <T> dbQuery(block: Transaction.() -> T): T = withContext(Dispatchers.IO) {
    transaction(statement = block)
}
