package com.bhromondishari.app

import io.ktor.http.URLBuilder
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class SpotCategory { Heritage, Museum, Nature, Waterfront, Faith }

internal data class TouristSpot(
    val id: Long,
    val name: String,
    val banglaName: String,
    val district: String,
    val division: String,
    val category: SpotCategory,
    val coordinates: Coordinates,
    val arrivalCoordinates: Coordinates = coordinates,
    val arrivalNote: String? = null,
)

internal data class TouristResult(val spot: TouristSpot, val distanceMeters: Double?)

internal fun findTouristSpots(
    query: String,
    category: SpotCategory?,
    origin: Coordinates?,
): List<TouristResult> {
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    val results = touristSpots.asSequence()
        .filter { category == null || it.category == category }
        .filter { spot ->
            val labels = listOfNotNull(
                spot.name, spot.banglaName, spot.district, spot.division,
                banglaAreaNames[spot.district], banglaAreaNames[spot.division],
            )
            words.all { word -> labels.any { it.contains(word, ignoreCase = true) } }
        }
        .map { TouristResult(it, origin?.distanceTo(it.coordinates)) }
    val order = if (origin == null) compareBy<TouristResult> { it.spot.name }
    else compareBy { it.distanceMeters }
    return results.sortedWith(order.thenBy { it.spot.id }).toList()
}

private fun Coordinates.distanceTo(other: Coordinates): Double {
    val radians = kotlin.math.PI / 180
    val latitudeDelta = (other.latitude - latitude) * radians
    val longitudeDelta = (other.longitude - longitude) * radians
    val halfChordSquared = sin(latitudeDelta / 2).let { it * it } +
        cos(latitude * radians) * cos(other.latitude * radians) *
        sin(longitudeDelta / 2).let { it * it }
    return 2 * 6_371_009 * asin(sqrt(halfChordSquared.coerceIn(0.0, 1.0)))
}

internal enum class TravelMode { Driving, Walking, Transit }

internal fun directionsUrl(destination: Coordinates, mode: TravelMode): String {
    require(destination.isValid)
    return URLBuilder("https://www.google.com/maps/dir/").apply {
        parameters.append("api", "1")
        // With no explicit origin, Maps uses the device location or asks for a starting point.
        parameters.append("destination", "${destination.latitude},${destination.longitude}")
        parameters.append("travelmode", mode.name.lowercase())
        parameters.append("dir_action", "navigate")
    }.buildString()
}
