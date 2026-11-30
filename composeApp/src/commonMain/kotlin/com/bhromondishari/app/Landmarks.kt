package com.bhromondishari.app

data class Coordinates(val latitude: Double, val longitude: Double) {
    val isValid: Boolean
        get() = latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
}

data class Landmark(
    val id: Long,
    val title: String?,
    val coordinates: Coordinates,
    val photoUrl: String?,
)

class LandmarkPhoto(val fileName: String, val mimeType: String, val bytes: ByteArray) {
    internal fun rejection(): PhotoRejection? {
        if (bytes.size > MaxLandmarkPhotoBytes) return PhotoRejection.TOO_LARGE
        val format = detectedLandmarkPhotoMime(bytes)
        if (format != mimeType.lowercase()) return PhotoRejection.UNSUPPORTED
        return null
    }
}

enum class PhotoRejection {
    UNSUPPORTED,
    TOO_LARGE,
    UNREADABLE,
}

const val MaxLandmarkPhotoBytes = 2 * 1024 * 1024

fun detectedLandmarkPhotoMime(bytes: ByteArray): String? = when {
    bytes.hasSignature(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
    bytes.hasSignature(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "image/png"
    bytes.hasSignature(0, 0x52, 0x49, 0x46, 0x46) &&
        bytes.hasSignature(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp"
    else -> null
}

private fun ByteArray.hasSignature(offset: Int, vararg signature: Int): Boolean =
    size >= offset + signature.size && signature.indices.all { index ->
        this[offset + index].toInt() and 0xFF == signature[index]
    }

private val decimalPattern = Regex("""[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?""")

internal fun parseCoordinates(latitude: String?, longitude: String?): Coordinates? {
    val lat = latitude?.trim()?.takeIf(decimalPattern::matches)?.toDoubleOrNull() ?: return null
    val lon = longitude?.trim()?.takeIf(decimalPattern::matches)?.toDoubleOrNull() ?: return null
    return Coordinates(lat, lon).takeIf(Coordinates::isValid)
}
