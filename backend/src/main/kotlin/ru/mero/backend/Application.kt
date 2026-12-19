package ru.mero.backend

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.application.createApplicationPlugin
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
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import org.jetbrains.exposed.sql.selectAll

private val applicationLogger = LoggerFactory.getLogger("MeroBackend")

private val swaggerUiPage = """
    <!DOCTYPE html>
    <html lang="ru">
    <head>
        <meta charset="UTF-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>Mero API</title>
        <link rel="stylesheet" href="/docs/assets/swagger-ui.css">
    </head>
    <body>
        <div id="swagger-ui"></div>
        <script src="/docs/assets/swagger-ui-bundle.js"></script>
        <script src="/docs/assets/swagger-ui-standalone-preset.js"></script>
        <script>
            window.onload = function () {
                SwaggerUIBundle({
                    url: "/openapi.yaml",
                    dom_id: "#swagger-ui",
                    presets: [SwaggerUIBundle.presets.apis, SwaggerUIStandalonePreset],
                    layout: "StandaloneLayout",
                    persistAuthorization: true
                });
            };
        </script>
    </body>
    </html>
""".trimIndent()

fun main() {
    val config = AppConfig.fromEnvironment()
    embeddedServer(Netty, port = config.port) {
        module(config)
    }.start(wait = true)
}

fun Application.module(config: AppConfig = AppConfig.fromEnvironment()) {
    val database = DatabaseFactory(config)
    database.init()
    val schedulerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    monitor.subscribe(ApplicationStopped) {
        schedulerScope.cancel()
        database.close()
    }

    val jwtService = JwtService(config)
    val authService = AuthService(config)
    val avatarService = AvatarService(config)
    val reviewService = ReviewService()
    val userService = UserService(avatarService, reviewService)
    val eventService = EventService()
    val favoriteService = FavoriteService()
    val chatService = ChatService()
    val reportService = ReportService(chatService)
    val eventChatService = EventChatService(chatService)
    val notificationService = NotificationService()
    val rateLimitService = RateLimitService()
    val timepadService = TimepadService(config, rateLimitService)
    if (config.schedulerEnabled) {
        schedulerScope.launch {
            while (isActive) {
                try {
                    eventService.processScheduledEvents()
                } catch (error: Throwable) {
                    applicationLogger.error("Scheduled event processing failed", error)
                }
                delay(60_000)
            }
        }
    }
    val openApiDocument = requireNotNull(Application::class.java.classLoader.getResource("openapi.yaml")).readText()

    install(createApplicationPlugin("BodyLimit") {
        onCall { call ->
            val isAvatarUpload = call.request.path().endsWith("/users/me/avatar")
            val limit = if (isAvatarUpload) 6 * 1024 * 1024 else 256 * 1024
            val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            val isChunked = call.request.headers[HttpHeaders.TransferEncoding] != null
            if (isChunked || (contentLength != null && contentLength > limit)) {
                throw ApiException(HttpStatusCode.PayloadTooLarge, "Размер запроса превышает допустимый предел")
            }
        }
    })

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
        status(HttpStatusCode.NotFound) { call, _ ->
            call.respond(HttpStatusCode.NotFound, ErrorResponse("Маршрут не найден"))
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
        for (page in listOf("privacy", "terms", "consent")) {
            val html = requireNotNull(Application::class.java.classLoader.getResource("legal/$page.html")).readText()
            get("/api/v1/legal/$page") { call.respondText(html, ContentType.Text.Html) }
        }
        get("/health") {
            try {
                dbQuery { Users.selectAll().limit(1).count() }
                call.respond(mapOf("status" to "ok", "service" to "mero-backend", "database" to "ok"))
            } catch (error: Throwable) {
                applicationLogger.error("Database health check failed", error)
                call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponse("База данных недоступна"))
            }
        }
        get("/uploads/{file}") { avatarService.serve(call) }
        get("/openapi.yaml") {
            call.respondText(openApiDocument, ContentType("application", "yaml"))
        }
        get("/docs") { call.respondText(swaggerUiPage, ContentType.Text.Html) }
        get("/docs/") { call.respondText(swaggerUiPage, ContentType.Text.Html) }
        get("/docs/assets/{file}") {
            val file = call.parameters["file"]!!
            val contentType = when (file) {
                "swagger-ui.css" -> ContentType.Text.CSS
                "swagger-ui-bundle.js", "swagger-ui-standalone-preset.js" -> ContentType.Application.JavaScript
                else -> notFound("Файл документации не найден")
            }
            val resource = Application::class.java.classLoader.getResource(
                "META-INF/resources/webjars/swagger-ui/5.17.14/$file",
            ) ?: notFound("Файл документации не найден")
            call.respondBytes(resource.readBytes(), contentType)
        }
        apiRoutes(
            authService,
            jwtService,
            userService,
            eventService,
            favoriteService,
            reviewService,
            reportService,
            eventChatService,
            chatService,
            notificationService,
            timepadService,
            avatarService,
            rateLimitService,
        )
    }
}
