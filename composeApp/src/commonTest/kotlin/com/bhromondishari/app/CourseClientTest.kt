package com.bhromondishari.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseClientTest {
    @Test
    fun listDecodesRowsIndependentlyAndUsesOnlyCourseQueryParameters() = runTest {
        val fixture = """
            [
              {"id":1,"title":"ঢাকা","lat":23.81,"lon":90.41,"image":"uploads/test%20photo.jpg"},
              {"id":"2","title":null,"lat":"0","lon":"-0.5","unknown":[1,2]},
              {"id":3,"title":"Missing point","lat":null,"lon":90.4},
              {"id":4,"title":"Inactive","lat":23,"lon":90,"is_active":"0"},
              {"id":5,"title":"North","lat":90,"lon":180,"image":"uploads/%2e%2e/api.php"},
              {"id":6,"title":"Out of range","lat":91,"lon":0},
              {"id":7,"title":"Non-finite","lat":"NaN","lon":0},
              {"id":8.5,"title":"Non-integer ID","lat":0,"lon":0},
              {"id":9,"title":"Malformed photo path","lat":0,"lon":0,"image":"uploads/invalid%zz.jpg"},
              {"id":10,"title":"External photo","lat":0,"lon":0,"image":"https://example.com/test.jpg"},
              {"id":1,"title":"Duplicate marker","lat":0,"lon":0},
              null
            ]
        """.trimIndent()
        val key = "fixture +/&?"
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                addHandler { request ->
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals("labs.anontech.info", request.url.host)
                    assertEquals("/cse489/exm3/api.php", request.url.encodedPath)
                    assertEquals(setOf("action", "key"), request.url.parameters.names())
                    assertEquals("get_landmarks", request.url.parameters["action"])
                    assertEquals(key, request.url.parameters["key"])
                    assertTrue(request.body.toByteArray().isEmpty())
                    respond(fixture)
                }
            }
        }
        try {
            val result = assertIs<CourseResult.Success<CourseCatalog>>(CourseClient(client).list(key)).value
            assertEquals(12, result.rowCount)
            assertEquals(listOf(1L, 2L, 5L, 9L, 10L), result.landmarks.map(Landmark::id))
            assertEquals("ঢাকা", result.landmarks[0].title)
            assertEquals(
                "https://labs.anontech.info/cse489/exm3/uploads/test%20photo.jpg",
                result.landmarks[0].photoUrl,
            )
            assertNull(result.landmarks[1].title)
            assertEquals(Coordinates(0.0, -0.5), result.landmarks[1].coordinates)
            assertTrue(result.landmarks.drop(1).all { it.photoUrl == null })
        } finally {
            client.close()
        }
    }

    @Test
    fun multipartUsesExactPartsUtf8TitleAndOptionalFileBytes() = runTest {
        val title = "旅行 · পরীক্ষা"
        val photo = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00, 0x7F)
        var calls = 0
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                addHandler { request ->
                    calls++
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals(setOf("action", "key"), request.url.parameters.names())
                    assertEquals("create_landmark", request.url.parameters["action"])
                    assertEquals("fixture", request.url.parameters["key"])
                    val type = assertNotNull(request.body.contentType)
                    assertEquals("multipart", type.contentType)
                    assertEquals("form-data", type.contentSubtype)
                    val boundary = assertNotNull(type.parameter("boundary"))
                    val body = request.body.toByteArray()
                    val text = body.decodeToString()
                    assertContains(text, "--$boundary")
                    assertEquals(
                        if (calls == 1) listOf("title", "lat", "lon") else listOf("title", "lat", "lon", "image"),
                        Regex("""(?:^|[ ;])name="?([a-z]+)"?(?=[;\r\n])""").findAll(text).map { it.groupValues[1] }.toList(),
                    )
                    assertContains(text, "\r\n\r\n$title\r\n")
                    assertContains(text, "\r\n\r\n0.0\r\n")
                    assertContains(text, "\r\n\r\n-90.25\r\n")
                    if (calls == 2) {
                        assertContains(text, "filename=\"place.jpg\"")
                        assertContains(text, "Content-Type: image/jpeg", ignoreCase = true)
                        assertTrue(body.asList().windowed(photo.size).any { it == photo.asList() })
                    }
                    respond(if (calls == 1) """{"id":"11"}""" else """{"id":12}""")
                }
            }
        }
        try {
            val course = CourseClient(client)
            val coordinates = Coordinates(0.0, -90.25)
            assertEquals(CourseResult.Success(11L), course.create("fixture", " $title ", coordinates, null))
            assertEquals(
                CourseResult.Success(12L),
                course.create("fixture", title, coordinates, LandmarkPhoto("place.jpg", "image/jpeg", photo)),
            )
            assertEquals(CourseResult.Rejected, course.create("fixture", title, Coordinates(91.0, 0.0), null))
            assertEquals(
                CourseResult.Rejected,
                course.create("fixture", title, coordinates, LandmarkPhoto("place.png", "image/png", photo)),
            )
            assertEquals(2, calls)
        } finally {
            client.close()
        }
    }

    @Test
    fun downloadAcceptsOnlyCanonicalCourseUploadWithoutCredentials() = runTest {
        val photo = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)
        var calls = 0
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                addHandler { request ->
                    calls++
                    assertEquals("labs.anontech.info", request.url.host)
                    assertEquals(HttpMethod.Get, request.method)
                    assertTrue(request.url.parameters.isEmpty())
                    when (request.url.encodedPath) {
                        "/cse489/exm3/uploads/place.jpg" -> respond(photo)
                        "/cse489/exm3/uploads/large.jpg" -> respond(
                            photo.copyOf(MaxLandmarkPhotoBytes + 1),
                        )
                        else -> error("Unexpected test request")
                    }
                }
            }
        }
        try {
            val course = CourseClient(client)
            val directory = "https://labs.anontech.info/cse489/exm3/"
            assertNull(course.loadPhoto("https://example.com/uploads/place.jpg"))
            assertNull(course.loadPhoto("${directory}api.php"))
            assertNull(course.loadPhoto("${directory}uploads/place.jpg?key=fixture"))
            assertNull(course.loadPhoto("${directory}uploads/%2e%2e/api.php"))
            assertContentEquals(photo, course.loadPhoto("${directory}uploads/place.jpg"))
            assertNull(course.loadPhoto("${directory}uploads/large.jpg"))
            assertEquals(2, calls)
        } finally {
            client.close()
        }
    }

    @Test
    fun malformedListAndForbiddenRemainDistinctFromEmptySuccess() = runTest {
        var calls = 0
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                addHandler {
                    when (++calls) {
                        1 -> respond("[]")
                        2 -> respond("""{"landmarks":[]}""")
                        3 -> respond("""{"error":"invalid_or_expired_key"}""", HttpStatusCode.Forbidden)
                        else -> error("Unexpected list request")
                    }
                }
            }
        }
        try {
            val course = CourseClient(client)
            assertEquals(CourseResult.Success(CourseCatalog(emptyList(), 0)), course.list("fixture"))
            assertEquals(CourseResult.Unavailable, course.list("fixture"))
            assertEquals(CourseResult.Forbidden, course.list("fixture"))
        } finally {
            client.close()
        }
    }

    @Test
    fun unacknowledgedCreateTimeoutIsUnknownAndDoesNotRetry() = runTest {
        var calls = 0
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                addHandler { request ->
                    calls++
                    throw HttpRequestTimeoutException(request)
                }
            }
        }
        try {
            val outcome = CourseClient(client).create("fixture", "Example", Coordinates(1.0, 2.0), null)
            assertEquals(CourseResult.Unknown, outcome)
            assertEquals(1, calls)
        } finally {
            client.close()
        }
    }
}
