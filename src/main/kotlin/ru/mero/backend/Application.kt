package ru.mero.backend

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.auth.authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import org.slf4j.event.Level

private val applicationLogger = LoggerFactory.getLogger("MeroBackend")

fun main() {
    val config = AppConfig.fromEnvironment()
    embeddedServer(Netty, port = config.port) {
        module(config)
    }.start(wait = true)
}

fun Application.module(config: AppConfig = AppConfig.fromEnvironment()) {
    val database = DatabaseFactory(config)
    database.init()
    monitor.subscribe(ApplicationStopped) { database.close() }

    val jwtService = JwtService(config)
    val authService = AuthService()
    val userService = UserService()
    val eventService = EventService()
    val chatService = ChatService()
    val notificationService = NotificationService()

    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        })
    }
    install(CallLogging) {
        level = Level.INFO
        filter { call -> call.request.path() != "/health" }
    }
    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header(HttpHeaders.CacheControl, "no-store")
    }
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(cause.status, ErrorResponse(cause.message))
        }
        exception<BadRequestException> { call, cause ->
            applicationLogger.debug("Bad request", cause)
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Некорректный запрос"))
        }
        exception<ContentTransformationException> { call, cause ->
            applicationLogger.debug("Cannot decode request", cause)
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Проверьте формат JSON и значения полей"))
        }
        exception<Throwable> { call, cause ->
            applicationLogger.error("Unhandled request error", cause)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Внутренняя ошибка сервера"))
        }
    }
    authentication {
        jwt("auth-jwt") {
            realm = "Mero API"
            verifier(jwtService.verifier)
            validate { credential ->
                val payload = credential.payload
                if (payload.subject != null && payload.id != null && payload.audience.contains(config.jwtAudience)) {
                    JWTPrincipal(payload)
                } else {
                    null
                }
            }
            challenge { _, _ ->
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Требуется действительный Bearer-токен"))
            }
        }
    }
    routing {
        get("/health") {
            call.respond(mapOf("status" to "ok", "service" to "mero-backend"))
        }
        apiRoutes(authService, jwtService, userService, eventService, chatService, notificationService)
    }
}
