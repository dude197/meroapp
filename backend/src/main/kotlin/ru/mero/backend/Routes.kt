package ru.mero.backend

import io.ktor.http.HttpStatusCode
import java.time.Duration
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.apiRoutes(
    authService: AuthService,
    jwtService: JwtService,
    userService: UserService,
    eventService: EventService,
    favoriteService: FavoriteService,
    reviewService: ReviewService,
    reportService: ReportService,
    eventChatService: EventChatService,
    chatService: ChatService,
    notificationService: NotificationService,
    timepadService: TimepadService,
    avatarService: AvatarService,
    rateLimitService: RateLimitService,
) {
    route("/api/v1") {
        route("/auth") {
            post("/register") {
                val user = authService.register(call.receive())
                call.respond(HttpStatusCode.Created, jwtService.issue(user))
            }
            post("/login") {
                val user = authService.login(call.receive())
                call.respond(jwtService.issue(user))
            }
            post("/forgot-password") {
                call.respond(authService.forgotPassword(call.receive()))
            }
            post("/reset-password") {
                authService.resetPassword(call.receive())
                call.respond(HttpStatusCode.NoContent)
            }
        }
        authenticate("auth-jwt") {
            post("/auth/logout") {
                jwtService.currentUser(call.principal())
                jwtService.logout(call.principal())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/auth/logout-all") {
                val user = jwtService.currentUser(call.principal())
                jwtService.logoutAll(parseUuid(user.id))
                call.respond(HttpStatusCode.NoContent)
            }
            get("/users/me") { call.respond(jwtService.currentUser(call.principal())) }
            post("/users/me/change-password") {
                val user = jwtService.currentUser(call.principal())
                val sessionId = parseUuid(call.principal<JWTPrincipal>()?.jwtId ?: unauthorized())
                authService.changePassword(parseUuid(user.id), sessionId, call.receive())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/users/me/avatar") {
                val user = jwtService.currentUser(call.principal())
                call.respond(avatarService.upload(parseUuid(user.id), call.receiveMultipart()))
            }
            put("/users/me") {
                val user = jwtService.currentUser(call.principal())
                call.respond(userService.update(parseUuid(user.id), call.receive()))
            }
            delete("/users/me") {
                val user = jwtService.currentUser(call.principal())
                userService.deleteAccount(parseUuid(user.id), call.receive())
                call.respond(HttpStatusCode.NoContent)
            }
            put("/users/{id}") {
                val current = jwtService.currentUser(call.principal())
                val id = parseUuid(call.parameters["id"]!!)
                if (current.id != id.toString() && !current.hasAccess(AccessPermission.MANAGE_USERS)) forbidden()
                call.respond(userService.update(id, call.receive()))
            }
            get("/users/me/events") {
                val user = jwtService.currentUser(call.principal())
                call.respond(eventService.forUser(parseUuid(user.id)))
            }
            get("/users/me/favorites") {
                val user = jwtService.currentUser(call.principal())
                call.respond(favoriteService.list(parseUuid(user.id)))
            }
            delete("/users/me/reviews/{reviewId}") {
                val user = jwtService.currentUser(call.principal())
                reviewService.delete(parseUuid(call.parameters["reviewId"]!!), parseUuid(user.id))
                call.respond(HttpStatusCode.NoContent)
            }
            get("/admin/users") {
                jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MANAGE_USERS)
                call.respond(userService.getAll())
            }
            patch("/admin/users/{id}/role") {
                val current = jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MANAGE_ROLES)
                val targetId = parseUuid(call.parameters["id"]!!)
                val request = call.receive<UpdateRoleRequest>()
                call.respond(userService.updateRole(targetId, parseUuid(current.id), request.role))
            }
            patch("/admin/users/{id}/status") {
                val current = jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MANAGE_USERS)
                val targetId = parseUuid(call.parameters["id"]!!)
                val request = call.receive<UpdateAccountStatusRequest>()
                call.respond(userService.updateAccountStatus(current, targetId, request.isBanned))
            }
            patch("/admin/events/{id}/moderation") {
                val admin = jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MODERATE_EVENTS)
                call.respond(
                    eventService.moderate(
                        parseUuid(call.parameters["id"]!!),
                        parseUuid(admin.id),
                        call.receive(),
                    ),
                )
            }
            get("/admin/events") {
                jwtService.currentUser(call.principal()).requireAccess(AccessPermission.VIEW_ADMIN_EVENTS)
                val status = call.queryParameters["status"]?.let { value ->
                    EventStatus.entries.find { it.name == value }
                        ?: badRequest("Неизвестный статус события: $value")
                }
                call.respond(eventService.listForAdmin(status))
            }
            get("/external/timepad/events") {
                val user = jwtService.currentUser(call.principal())
                rateLimitService.check("timepad:read:${user.id}", 30, Duration.ofMinutes(1))
                call.respond(timepadService.fetchEvents(user.id))
            }
            post("/reports") {
                val user = jwtService.currentUser(call.principal())
                call.respond(
                    HttpStatusCode.Created,
                    reportService.create(parseUuid(user.id), call.receive()),
                )
            }
            get("/reports") {
                val user = jwtService.currentUser(call.principal())
                call.respond(reportService.own(parseUuid(user.id)))
            }
            get("/admin/reports") {
                jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MODERATE_REPORTS)
                val resolved = call.booleanQueryParameter("isResolved")
                call.respond(reportService.list(resolved))
            }
            patch("/admin/reports/{id}") {
                val admin = jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MODERATE_REPORTS)
                val request = call.receive<UpdateReportRequest>()
                call.respond(reportService.update(parseUuid(call.parameters["id"]!!), parseUuid(admin.id), request.isResolved))
            }
            eventRoutes(eventService, favoriteService, reviewService, eventChatService, jwtService)
            chatRoutes(chatService, jwtService)
            notificationRoutes(notificationService, jwtService)
        }
    }
}

private fun Route.eventRoutes(
    service: EventService,
    favoriteService: FavoriteService,
    reviewService: ReviewService,
    eventChatService: EventChatService,
    jwtService: JwtService,
) {
    route("/events") {
        get {
            jwtService.currentUser(call.principal())
            val query = EventQuery(
                city = call.queryParameters["city"],
                tag = call.queryParameters["tag"],
                query = call.queryParameters["q"],
                isFree = call.booleanQueryParameter("isFree"),
                hot = call.booleanQueryParameter("hot") ?: false,
                includePast = call.booleanQueryParameter("includePast") ?: false,
                lat = call.doubleQueryParameter("lat"),
                lng = call.doubleQueryParameter("lng"),
                radiusKm = call.doubleQueryParameter("radiusKm"),
                limit = call.intQueryParameter("limit") ?: 50,
                offset = call.intQueryParameter("offset") ?: 0,
            )
            call.respond(service.list(query))
        }
        post {
            val admin = jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MANAGE_EVENTS)
            call.respond(HttpStatusCode.Created, service.create(parseUuid(admin.id), call.receive()))
        }
        get("/{id}") {
            val user = jwtService.currentUser(call.principal())
            val event = service.getById(parseUuid(call.parameters["id"]!!))
            if (event.moderationStatus == ModerationStatus.rejected && !user.isAdministrator()) {
                notFound("Событие не найдено")
            }
            call.respond(event)
        }
        put("/{id}") {
            jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MANAGE_EVENTS)
            call.respond(service.update(parseUuid(call.parameters["id"]!!), call.receive()))
        }
        delete("/{id}") {
            jwtService.currentUser(call.principal()).requireAccess(AccessPermission.DELETE_EVENTS)
            service.delete(parseUuid(call.parameters["id"]!!))
            call.respond(HttpStatusCode.NoContent)
        }
        post("/{id}/join") {
            val user = jwtService.currentUser(call.principal())
            call.respond(service.join(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        delete("/{id}/join") {
            val user = jwtService.currentUser(call.principal())
            service.leave(parseUuid(call.parameters["id"]!!), parseUuid(user.id))
            call.respond(HttpStatusCode.NoContent)
        }
        post("/{id}/favorite") {
            val user = jwtService.currentUser(call.principal())
            call.respond(favoriteService.add(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        delete("/{id}/favorite") {
            val user = jwtService.currentUser(call.principal())
            call.respond(favoriteService.remove(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        post("/{id}/waitlist") {
            val user = jwtService.currentUser(call.principal())
            call.respond(
                HttpStatusCode.Created,
                service.joinWaitlist(parseUuid(call.parameters["id"]!!), parseUuid(user.id)),
            )
        }
        delete("/{id}/waitlist") {
            val user = jwtService.currentUser(call.principal())
            service.leaveWaitlist(parseUuid(call.parameters["id"]!!), parseUuid(user.id))
            call.respond(HttpStatusCode.NoContent)
        }
        get("/{id}/reviews") {
            jwtService.currentUser(call.principal())
            call.respond(reviewService.list(parseUuid(call.parameters["id"]!!)))
        }
        post("/{id}/reviews") {
            val user = jwtService.currentUser(call.principal())
            call.respond(
                HttpStatusCode.Created,
                reviewService.upsert(parseUuid(call.parameters["id"]!!), parseUuid(user.id), call.receive()),
            )
        }
        get("/chat-previews") {
            val user = jwtService.currentUser(call.principal())
            call.respond(eventChatService.previews(parseUuid(user.id)))
        }
        get("/{id}/participants") {
            val user = jwtService.currentUser(call.principal())
            call.respond(eventChatService.participants(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        get("/{id}/chat") {
            val user = jwtService.currentUser(call.principal())
            call.respond(eventChatService.open(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        get("/{id}/chat/messages") {
            val user = jwtService.currentUser(call.principal())
            call.respond(eventChatService.messages(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        post("/{id}/chat/messages") {
            val user = jwtService.currentUser(call.principal())
            val request = call.receive<SendMessageRequest>()
            call.respond(
                HttpStatusCode.Created,
                eventChatService.send(
                    parseUuid(call.parameters["id"]!!),
                    parseUuid(user.id),
                    request.text,
                ),
            )
        }
    }
}

private fun Route.chatRoutes(service: ChatService, jwtService: JwtService) {
    route("/chats") {
        get {
            val user = jwtService.currentUser(call.principal())
            call.respond(service.list(parseUuid(user.id)))
        }
        post {
            val user = jwtService.currentUser(call.principal())
            val request = call.receive<CreateChatRequest>()
            call.respond(
                HttpStatusCode.Created,
                service.createDirect(parseUuid(user.id), parseUuid(request.userId, "userId")),
            )
        }
        get("/{id}/messages") {
            val user = jwtService.currentUser(call.principal())
            call.respond(service.messages(parseUuid(call.parameters["id"]!!), parseUuid(user.id)))
        }
        post("/{id}/messages") {
            val user = jwtService.currentUser(call.principal())
            val request = call.receive<SendMessageRequest>()
            call.respond(
                HttpStatusCode.Created,
                service.send(parseUuid(call.parameters["id"]!!), parseUuid(user.id), request.text),
            )
        }
        patch("/{chatId}/messages/{messageId}/moderation") {
            val moderator = jwtService.currentUser(call.principal()).requireAccess(AccessPermission.MODERATE_MESSAGES)
            call.respond(
                service.moderateMessage(
                    parseUuid(call.parameters["chatId"]!!),
                    parseUuid(call.parameters["messageId"]!!),
                    parseUuid(moderator.id),
                    call.receive(),
                ),
            )
        }
    }
}

private fun Route.notificationRoutes(service: NotificationService, jwtService: JwtService) {
    route("/notifications") {
        get {
            val user = jwtService.currentUser(call.principal())
            call.respond(service.list(parseUuid(user.id)))
        }
        get("/unread-count") {
            val user = jwtService.currentUser(call.principal())
            call.respond(service.unreadCount(parseUuid(user.id)))
        }
        delete {
            val user = jwtService.currentUser(call.principal())
            service.deleteAll(parseUuid(user.id))
            call.respond(HttpStatusCode.NoContent)
        }
        delete("/{id}") {
            val user = jwtService.currentUser(call.principal())
            service.delete(parseUuid(call.parameters["id"]!!), parseUuid(user.id))
            call.respond(HttpStatusCode.NoContent)
        }
        post("/read-all") {
            val user = jwtService.currentUser(call.principal())
            service.markAllRead(parseUuid(user.id))
            call.respond(HttpStatusCode.NoContent)
        }
        post("/{id}/read") {
            val user = jwtService.currentUser(call.principal())
            service.markRead(parseUuid(call.parameters["id"]!!), parseUuid(user.id))
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun ApplicationCall.booleanQueryParameter(name: String): Boolean? {
    val value = request.queryParameters[name] ?: return null
    return value.toBooleanStrictOrNull() ?: badRequest("Параметр $name должен быть true или false")
}

private fun ApplicationCall.doubleQueryParameter(name: String): Double? {
    val value = request.queryParameters[name] ?: return null
    return value.toDoubleOrNull() ?: badRequest("Параметр $name должен быть числом")
}

private fun ApplicationCall.intQueryParameter(name: String): Int? {
    val value = request.queryParameters[name] ?: return null
    return value.toIntOrNull() ?: badRequest("Параметр $name должен быть целым числом")
}

private suspend fun ApplicationCall.currentUser(jwtService: JwtService): UserDto =
    jwtService.currentUser(principal<JWTPrincipal>())
