package ru.mero.backend

import io.ktor.http.ContentType
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.http.content.MultiPartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondBytes
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update
import java.io.File
import java.time.Instant
import java.util.UUID

class AvatarService(config: AppConfig) {
    private val directory = File(config.uploadDirectory).canonicalFile.apply { mkdirs() }

    suspend fun upload(userId: UUID, multipart: MultiPartData): UserDto {
        var saved: File? = null
        try {
            multipart.forEachPart { part ->
                if (part is PartData.FileItem) {
                    if (saved != null) badRequest("Загрузите только один файл")
                    val extension = when (part.contentType) {
                        ContentType.Image.PNG -> "png"
                        ContentType.Image.JPEG -> "jpg"
                        ContentType("image", "webp") -> "webp"
                        else -> badRequest("Поддерживаются PNG, JPEG и WebP")
                    }
                    val bytes = part.provider().toInputStream().use { it.readNBytes(MAX_AVATAR_BYTES + 1) }
                    if (bytes.size > MAX_AVATAR_BYTES) badRequest("Изображение не должно превышать 5 МБ")
                    if (!hasValidSignature(bytes, extension)) badRequest("Содержимое файла не соответствует изображению")
                    val file = File(directory, "${UUID.randomUUID()}.$extension")
                    withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                    saved = file
                }
            }
            val file = saved ?: badRequest("Добавьте файл изображения")
            val previousAvatar = dbQuery {
                Users.selectAll().where { Users.id eq userId }.single()[Users.avatar]
            }
            val updatedUser = dbQuery {
                Users.update({ Users.id eq userId }) {
                    it[avatar] = "/uploads/${file.name}"
                    it[updatedAt] = Instant.now()
                }
                Users.selectAll().where { Users.id eq userId }.single().toUserDto()
            }
            deleteUploadedAvatar(previousAvatar)
            return updatedUser
        } catch (error: Throwable) {
            saved?.delete()
            throw error
        }
    }

    suspend fun serve(call: ApplicationCall) {
        val filename = call.parameters["file"] ?: notFound("Файл не найден")
        if (!FILENAME_REGEX.matches(filename)) notFound("Файл не найден")
        val file = File(directory, filename).canonicalFile
        if (file.parentFile != directory || !file.isFile) notFound("Файл не найден")
        val contentType = when (file.extension) {
            "png" -> ContentType.Image.PNG
            "jpg" -> ContentType.Image.JPEG
            "webp" -> ContentType("image", "webp")
            else -> notFound("Файл не найден")
        }
        call.respondBytes(file.readBytes(), contentType)
    }

    fun deleteUploadedAvatar(path: String) {
        if (!path.startsWith("/uploads/")) return
        val filename = path.substringAfterLast('/')
        if (!FILENAME_REGEX.matches(filename)) return
        val file = File(directory, filename).canonicalFile
        if (file.parentFile == directory) file.delete()
    }

    private fun hasValidSignature(bytes: ByteArray, extension: String): Boolean = when (extension) {
        "png" -> bytes.size >= 8 && bytes.take(8) == PNG_SIGNATURE.toList()
        "jpg" -> bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        "webp" -> bytes.size >= 12 &&
            bytes.sliceArray(0..3).decodeToString() == "RIFF" &&
            bytes.sliceArray(8..11).decodeToString() == "WEBP"
        else -> false
    }

    private companion object {
        const val MAX_AVATAR_BYTES = 5 * 1024 * 1024
        val PNG_SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        val FILENAME_REGEX = Regex("[0-9a-f-]{36}\\.(png|jpg|webp)")
    }
}
