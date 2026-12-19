package ru.mero.backend

import at.favre.lib.crypto.bcrypt.BCrypt
import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.jwt.JWTPrincipal
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Date
import java.util.UUID

class JwtService(private val config: AppConfig) {
    private val algorithm = Algorithm.HMAC256(config.jwtSecret)
    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.jwtIssuer)
        .withAudience(config.jwtAudience)
        .build()

    suspend fun issue(user: UserDto): AuthResponse {
        val userId = parseUuid(user.id)
        val sessionId = UUID.randomUUID()
        val now = Instant.now()
        val expiresAt = now.plusSeconds(config.tokenTtlHours * 3600)
        dbQuery {
            AuthSessions.insertIgnore {
                it[id] = sessionId
                it[AuthSessions.userId] = userId
                it[AuthSessions.expiresAt] = expiresAt
                it[createdAt] = now
            }
        }
        val token = JWT.create()
            .withIssuer(config.jwtIssuer)
            .withAudience(config.jwtAudience)
            .withSubject(user.id)
            .withJWTId(sessionId.toString())
            .withIssuedAt(Date.from(now))
            .withExpiresAt(Date.from(expiresAt))
            .sign(algorithm)
        return AuthResponse(user, token, config.tokenTtlHours * 3600)
    }

    suspend fun currentUser(principal: JWTPrincipal?): UserDto {
        val userId = principal?.subject?.let { parseUuid(it, "sub") } ?: unauthorized()
        val sessionId = principal.jwtId?.let { parseUuid(it, "jti") } ?: unauthorized()
        return dbQuery {
            val row = (AuthSessions innerJoin Users).selectAll().where {
                (AuthSessions.id eq sessionId) and (AuthSessions.userId eq userId)
            }.singleOrNull() ?: unauthorized("Сессия не найдена")
            val session = row[AuthSessions.revokedAt] == null && row[AuthSessions.expiresAt].isAfter(Instant.now())
            if (!session || !row[Users.isActive] || row[Users.isBanned]) {
                unauthorized("Сессия недействительна")
            }
            row.toUserDto()
        }
    }

    suspend fun logout(principal: JWTPrincipal?) {
        val sessionId = principal?.jwtId?.let { parseUuid(it, "jti") } ?: unauthorized()
        dbQuery {
            AuthSessions.update({ AuthSessions.id eq sessionId }) {
                it[revokedAt] = Instant.now()
            }
        }
    }

    suspend fun logoutAll(userId: UUID) = dbQuery {
        AuthSessions.update({ AuthSessions.userId eq userId }) {
            it[revokedAt] = Instant.now()
        }
    }
}

class AuthService(private val config: AppConfig) {
    private val rateLimiter = LoginRateLimiter()
    private val secureRandom = SecureRandom()

    suspend fun register(request: RegisterRequest): UserDto {
        // Legacy clients do not collect consent. Never backfill consent for them.
        if (request.consentVersion != null && request.consentVersion != "1.0") badRequest("Обновите приложение и проверьте условия регистрации")
        val phone = normalizePhone(request.phone)
        validatePassword(request.password)
        if (request.firstName.isBlank()) badRequest("Введите имя")
        if (request.firstName.trim().length > 100) badRequest("Имя не может быть длиннее 100 символов")
        if (request.lastName.trim().length > 100) badRequest("Фамилия не может быть длиннее 100 символов")
        if (request.city != null && request.city.trim().length > 100) badRequest("Название города не может быть длиннее 100 символов")
        if (request.avatar.length > 500) badRequest("Ссылка на аватар не может быть длиннее 500 символов")
        validateAge(request.age)
        val now = Instant.now()
        val id = UUID.randomUUID()
        return dbQuery {
            val inserted = Users.insertIgnore {
                it[Users.id] = id
                it[Users.phone] = phone
                it[consentVersion] = request.consentVersion
                it[consentAt] = request.consentVersion?.let { now }
                it[passwordHash] = BCrypt.withDefaults().hashToString(12, request.password.toCharArray())
                it[firstName] = request.firstName.trim()
                it[lastName] = request.lastName.trim()
                it[city] = request.city.nullIfBlank()
                it[age] = request.age
                it[avatar] = request.avatar.ifBlank { "user-male-circle--v2" }
                it[createdAt] = now
                it[updatedAt] = now
            }
            if (inserted.insertedCount == 0) conflict("Пользователь с таким номером уже зарегистрирован")
            Users.selectAll().where { Users.id eq id }.single().toUserDto()
        }
    }

    suspend fun login(request: LoginRequest): UserDto {
        val phone = normalizePhone(request.phone)
        rateLimiter.check(phone)
        val user = dbQuery {
            Users.selectAll().where { Users.phone eq phone }.singleOrNull()
        }
        val valid = user != null && BCrypt.verifyer().verify(
            request.password.toCharArray(),
            user[Users.passwordHash],
        ).verified
        if (!valid) {
            rateLimiter.failure(phone)
            unauthorized("Неверный телефон или пароль")
        }
        if (!user[Users.isActive] || user[Users.isBanned]) {
            throw ApiException(HttpStatusCode.Forbidden, "Аккаунт заблокирован")
        }
        rateLimiter.success(phone)
        return user.toUserDto()
    }

    suspend fun changePassword(userId: UUID, sessionId: UUID, request: ChangePasswordRequest) {
        validatePassword(request.newPassword)
        if (request.currentPassword == request.newPassword) badRequest("Новый пароль должен отличаться от текущего")
        dbQuery {
            val user = Users.selectAll().where { Users.id eq userId }.singleOrNull()
                ?: notFound("Пользователь не найден")
            val valid = BCrypt.verifyer().verify(
                request.currentPassword.toCharArray(),
                user[Users.passwordHash],
            ).verified
            if (!valid) unauthorized("Текущий пароль указан неверно")
            Users.update({ Users.id eq userId }) {
                it[passwordHash] = BCrypt.withDefaults().hashToString(12, request.newPassword.toCharArray())
                it[updatedAt] = Instant.now()
            }
            AuthSessions.update({ (AuthSessions.userId eq userId) and (AuthSessions.id neq sessionId) }) {
                it[revokedAt] = Instant.now()
            }
            createNotification(userId, "Пароль изменён", "Пароль вашего аккаунта был изменён")
        }
    }

    suspend fun forgotPassword(request: ForgotPasswordRequest): ForgotPasswordResponse {
        val phone = normalizePhone(request.phone)
        val message = "Если аккаунт существует, код восстановления отправлен"
        val code = String.format("%06d", secureRandom.nextInt(1_000_000))
        return dbQuery {
            val user = Users.selectAll().where { Users.phone eq phone }.forUpdate().singleOrNull()
                ?: return@dbQuery ForgotPasswordResponse(message)
            if (!user[Users.isActive] || user[Users.isBanned]) return@dbQuery ForgotPasswordResponse(message)
            val userId = user[Users.id]
            val now = Instant.now()
            val latest = PasswordResetRequests.selectAll().where { PasswordResetRequests.userId eq userId }
                .orderBy(PasswordResetRequests.createdAt to SortOrder.DESC).firstOrNull()
            if (latest != null && latest[PasswordResetRequests.createdAt].isAfter(now.minusSeconds(60))) {
                throw ApiException(HttpStatusCode.TooManyRequests, "Повторный код можно запросить через минуту")
            }
            val hourlyCount = PasswordResetRequests.selectAll().where {
                (PasswordResetRequests.userId eq userId) and
                    (PasswordResetRequests.createdAt greaterEq now.minusSeconds(3600))
            }.count()
            if (hourlyCount >= 5) {
                throw ApiException(HttpStatusCode.TooManyRequests, "Слишком много запросов восстановления")
            }
            PasswordResetRequests.deleteWhere { PasswordResetRequests.userId eq userId }
            PasswordResetRequests.insert {
                it[id] = UUID.randomUUID()
                it[PasswordResetRequests.userId] = userId
                it[codeHash] = recoveryCodeHash(userId, code)
                it[expiresAt] = now.plusSeconds(600)
                it[createdAt] = now
            }
            ForgotPasswordResponse(
                message = message,
                debugCode = code.takeUnless { config.environment.equals("production", ignoreCase = true) },
            )
        }
    }

    suspend fun resetPassword(request: ResetPasswordRequest) {
        val phone = normalizePhone(request.phone)
        validatePassword(request.newPassword)
        dbQuery {
            val user = Users.selectAll().where { Users.phone eq phone }.singleOrNull()
                ?: unauthorized("Неверный или истёкший код")
            val userId = user[Users.id]
            val reset = PasswordResetRequests.selectAll().where {
                (PasswordResetRequests.userId eq userId) and PasswordResetRequests.usedAt.isNull()
            }.orderBy(PasswordResetRequests.createdAt to SortOrder.DESC).forUpdate().firstOrNull()
                ?: unauthorized("Неверный или истёкший код")
            if (reset[PasswordResetRequests.expiresAt] <= Instant.now() || reset[PasswordResetRequests.attempts] >= 5) {
                unauthorized("Неверный или истёкший код")
            }
            val expected = recoveryCodeHash(userId, request.code)
            if (reset[PasswordResetRequests.codeHash] != expected) {
                PasswordResetRequests.update({ PasswordResetRequests.id eq reset[PasswordResetRequests.id] }) {
                    it[attempts] = reset[PasswordResetRequests.attempts] + 1
                }
                unauthorized("Неверный или истёкший код")
            }
            val now = Instant.now()
            Users.update({ Users.id eq userId }) {
                it[passwordHash] = BCrypt.withDefaults().hashToString(12, request.newPassword.toCharArray())
                it[updatedAt] = now
            }
            PasswordResetRequests.update({ PasswordResetRequests.id eq reset[PasswordResetRequests.id] }) {
                it[usedAt] = now
            }
            AuthSessions.update({ AuthSessions.userId eq userId }) { it[revokedAt] = now }
            createNotification(userId, "Пароль восстановлен", "Пароль вашего аккаунта был изменён", createdAt = now)
        }
    }

    private fun recoveryCodeHash(userId: UUID, code: String): String {
        val input = "$userId:$code"
        return MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun normalizePhone(raw: String): String {
            var digits = raw.filter { it.isDigit() }
            if (digits.length == 11 && digits.startsWith("8")) digits = "7${digits.drop(1)}"
            if (digits.length !in 10..15) badRequest("Введите корректный номер телефона")
            return if (digits.length == 11 && digits.startsWith("7")) "+$digits" else {
                if (raw.trim().startsWith("+")) "+$digits" else digits
            }
        }

        fun validatePassword(password: String) {
            if (password.length < 6) badRequest("Пароль должен быть не менее 6 символов")
            if (password.toByteArray().size > 72) badRequest("Пароль должен занимать не более 72 байт")
        }

        fun validateAge(age: Int?) {
            if (age != null && age !in 14..120) badRequest("Возраст должен быть от 14 до 120 лет")
        }
    }
}

private class LoginRateLimiter {
    private val lockDurations = listOf(30L, 60L, 180L, 600L)

    suspend fun check(phone: String) {
        dbQuery {
            val row = LoginAttempts.selectAll().where { LoginAttempts.phone eq phone }.singleOrNull() ?: return@dbQuery
            val lockedUntil = row[LoginAttempts.lockedUntil] ?: return@dbQuery
            val seconds = lockedUntil.epochSecond - Instant.now().epochSecond
            if (seconds > 0) {
                throw ApiException(HttpStatusCode.TooManyRequests, "Слишком много попыток. Повторите через $seconds сек")
            }
        }
    }

    suspend fun failure(phone: String) {
        dbQuery {
            LoginAttempts.insertIgnore {
                it[LoginAttempts.phone] = phone
                it[count] = 0
            }
            val row = LoginAttempts.selectAll().where { LoginAttempts.phone eq phone }.forUpdate().single()
            val count = row[LoginAttempts.count] + 1
            val lockedUntil = if (count >= 5) {
                val index = (count - 5).coerceAtMost(lockDurations.lastIndex)
                Instant.now().plusSeconds(lockDurations[index])
            } else {
                null
            }
            LoginAttempts.update({ LoginAttempts.phone eq phone }) {
                it[LoginAttempts.count] = count
                it[LoginAttempts.lockedUntil] = lockedUntil
            }
        }
    }

    suspend fun success(phone: String) = dbQuery {
        LoginAttempts.deleteWhere { LoginAttempts.phone eq phone }
    }
}
