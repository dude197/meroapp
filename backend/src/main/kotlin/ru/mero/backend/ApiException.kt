package ru.mero.backend

import io.ktor.http.HttpStatusCode

class ApiException(
    val status: HttpStatusCode,
    override val message: String,
) : RuntimeException(message)

fun badRequest(message: String): Nothing = throw ApiException(HttpStatusCode.BadRequest, message)
fun unauthorized(message: String = "Требуется авторизация"): Nothing =
    throw ApiException(HttpStatusCode.Unauthorized, message)
fun forbidden(message: String = "Недостаточно прав"): Nothing =
    throw ApiException(HttpStatusCode.Forbidden, message)
fun notFound(message: String): Nothing = throw ApiException(HttpStatusCode.NotFound, message)
fun conflict(message: String): Nothing = throw ApiException(HttpStatusCode.Conflict, message)
