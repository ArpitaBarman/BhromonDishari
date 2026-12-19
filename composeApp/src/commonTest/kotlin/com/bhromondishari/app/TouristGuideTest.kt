package com.bhromondishari.app

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.encodedPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TouristGuideTest {
    @Test
    fun catalogPinsHaveUniqueIdsAndValidCoordinates() {
        assertEquals(touristSpots.size, touristSpots.distinctBy { it.id }.size)
        assertEquals(8, touristSpots.map { it.division }.distinct().size)
        assertTrue(touristSpots.all { it.coordinates.isValid && it.arrivalCoordinates.isValid })
    }

    @Test
    fun searchMatchesBanglaNamesAndRegionTogetherWithCategory() {
        val results = findTouristSpots("  ঢাকেশ্বরী   ঢাকা ", SpotCategory.Faith, origin = null)
        assertEquals("Dhakeshwari Temple", results.single().spot.name)
        assertNull(results.single().distanceMeters)
        assertTrue(findTouristSpots("ঢাকেশ্বরী", SpotCategory.Museum, origin = null).isEmpty())
    }

    @Test
    fun nearbyPlacesAreSortedByStraightLineDistance() {
        val fort = touristSpots.single { it.name == "Lalbagh Fort" }
        val results = findTouristSpots("", category = null, origin = fort.coordinates)
        assertEquals(fort, results.first().spot)
        assertEquals(0.0, results.first().distanceMeters)
        val distances = results.map { checkNotNull(it.distanceMeters) }
        assertEquals(distances.sorted(), distances)
    }

    @Test
    fun directionsUseBoatDeparturePointAndLeaveOriginToMaps() {
        val karamjal = touristSpots.single { it.name.startsWith("Karamjal") }
        assertTrue(karamjal.coordinates != karamjal.arrivalCoordinates)

        val route = Url(directionsUrl(karamjal.arrivalCoordinates, TravelMode.Walking))
        assertEquals(URLProtocol.HTTPS, route.protocol)
        assertEquals("www.google.com", route.host)
        assertEquals("/maps/dir/", route.encodedPath)
        assertEquals("1", route.parameters["api"])
        assertEquals("22.47874,89.59157", route.parameters["destination"])
        assertEquals("walking", route.parameters["travelmode"])
        assertEquals("navigate", route.parameters["dir_action"])
        assertNull(route.parameters["origin"])
    }
}
