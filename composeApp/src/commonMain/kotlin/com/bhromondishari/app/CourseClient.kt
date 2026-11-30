package com.bhromondishari.app

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLPathPart
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val CourseDirectory = "https://labs.anontech.info/cse489/exm3/"
private const val CourseScript = "${CourseDirectory}api.php"

sealed interface CourseResult<out T> {
    data class Success<T>(val value: T) : CourseResult<T>
    data object Forbidden : CourseResult<Nothing>
    data object Unavailable : CourseResult<Nothing>
    data object Rejected : CourseResult<Nothing>
    data object Unknown : CourseResult<Nothing>
}

data class CourseCatalog(val landmarks: List<Landmark>, val rowCount: Int)

class CourseClient(private val client: HttpClient) {
    suspend fun list(key: String): CourseResult<CourseCatalog> =
        courseResultOr(CourseResult.Unavailable) {
            val response = client.get(CourseScript) {
                parameter("action", "get_landmarks")
                parameter("key", key)
            }
            when (response.status) {
                HttpStatusCode.Forbidden -> CourseResult.Forbidden
                HttpStatusCode.OK -> {
                    val rows = Json.parseToJsonElement(response.bodyAsText()) as? JsonArray
                        ?: return@courseResultOr CourseResult.Unavailable
                    val landmarks = rows.mapNotNull { (it as? JsonObject)?.toLandmark() }
                        .distinctBy(Landmark::id)
                    CourseResult.Success(CourseCatalog(landmarks, rows.size))
                }
                else -> CourseResult.Unavailable
            }
        }

    suspend fun create(
        key: String,
        title: String,
        coordinates: Coordinates,
        photo: LandmarkPhoto?,
    ): CourseResult<Long> {
        if (title.isBlank() || !coordinates.isValid || photo?.rejection() != null) {
            return CourseResult.Rejected
        }
        return courseResultOr(CourseResult.Unknown) {
            val response = client.post(CourseScript) {
                parameter("action", "create_landmark")
                parameter("key", key)
                setBody(MultiPartFormDataContent(formData {
                    append("title", title.trim())
                    append("lat", coordinates.latitude.toString())
                    append("lon", coordinates.longitude.toString())
                    if (photo != null) {
                        append("image", photo.bytes, Headers.build {
                            append(HttpHeaders.ContentType, photo.mimeType.lowercase())
                            append(HttpHeaders.ContentDisposition, "filename=\"${photo.safeFileName()}\"")
                        })
                    }
                }))
            }
            when {
                response.status == HttpStatusCode.Forbidden -> CourseResult.Forbidden
                response.status == HttpStatusCode.OK -> {
                    val id = (Json.parseToJsonElement(response.bodyAsText()) as? JsonObject)
                        ?.value("id")?.trim()?.toLongOrNull()
                    if (id == null) CourseResult.Unknown else CourseResult.Success(id)
                }
                response.status.value in 400..499 && response.status != HttpStatusCode.RequestTimeout ->
                    CourseResult.Rejected
                else -> CourseResult.Unknown
            }
        }
    }

    suspend fun loadPhoto(url: String): ByteArray? {
        if (!url.startsWith(CourseDirectory) || coursePhotoUrl(url.removePrefix(CourseDirectory)) != url) {
            return null
        }
        return courseResultOr(null) {
            client.prepareGet(url).execute { response ->
                if (response.status != HttpStatusCode.OK) return@execute null
                val limit = MaxLandmarkPhotoBytes.toLong()
                val declaredSize = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                if (declaredSize != null && declaredSize > limit) return@execute null
                val bytes = response.bodyAsChannel().readRemaining(limit + 1).readByteArray()
                bytes.takeIf { it.size <= limit && detectedLandmarkPhotoMime(it) != null }
            }
        }
    }
}

private inline fun <T> courseResultOr(fallback: T, block: () -> T): T = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    fallback
}

private fun JsonObject.toLandmark(): Landmark? {
    val id = value("id")?.trim()?.toLongOrNull() ?: return null
    val point = parseCoordinates(value("lat"), value("lon")) ?: return null
    val active = value("is_active")?.trim()
    if (active.equals("false", ignoreCase = true) || active?.toDoubleOrNull() == 0.0) return null
    val title = text("title")?.trim()?.takeIf(String::isNotEmpty)
    return Landmark(id, title, point, text("image")?.let(::coursePhotoUrl))
}

private fun JsonObject.value(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content

private fun coursePhotoUrl(rawPath: String): String? {
    if (!rawPath.startsWith("uploads/")) return null
    val segments = rawPath.split('/').map { encoded ->
        try {
            val segment = encoded.decodeURLPart()
            if (segment.isBlank() || segment == "." || segment == ".." ||
                segment.any { it in "/\\?#%" || it.code < 32 || it.code == 127 }
            ) return null
            segment.encodeURLPathPart()
        } catch (_: Exception) {
            return null
        }
    }
    return CourseDirectory + segments.joinToString("/")
}

private fun LandmarkPhoto.safeFileName(): String {
    val safe = fileName.map { char ->
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "._-") char else '_'
    }.joinToString("").trim('.').take(120)
    val extension = if (mimeType.equals("image/jpeg", ignoreCase = true)) "jpg" else mimeType.substringAfter('/')
    return safe.takeIf(String::isNotBlank) ?: "landmark.$extension"
}
