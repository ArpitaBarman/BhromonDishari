package com.bhromondishari.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppControllerTest {
    @Test
    fun duplicateSubmitsAndUnknownRecoveryKeepOnePostUntilDeliberateRetry() = runTest {
        var postCalls = 0
        var getCalls = 0
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    when (request.url.parameters["action"]) {
                        "create_landmark" -> when (++postCalls) {
                            1 -> respond("missing id")
                            2 -> respond("""{"id":"11"}""")
                            else -> error("Unexpected duplicate POST")
                        }
                        "get_landmarks" -> when (++getCalls) {
                            1 -> respond("[]")
                            2 -> respond("""[{"id":7,"lat":null,"lon":0}]""")
                            3 -> throw HttpRequestTimeoutException(request)
                            4 -> respond("""[{"id":11,"title":"試験","lat":0,"lon":0}]""")
                            else -> error("Unexpected GET")
                        }
                        else -> error("Unexpected action")
                    }
                }
            }
        }
        try {
            val keys = MemoryKeys()
            val controller = AppController(FixtureProfiles, CourseClient(client), keys, this)
            controller.signIn("first", "password")
            advanceUntilIdle()
            controller.connect("fixture")
            advanceUntilIdle()
            assertEquals(CatalogStatus.Empty, controller.state.value.catalog)
            controller.openDraft()
            controller.updateTitle("試験")
            controller.updateLatitude("NaN")
            controller.updateLongitude("0")
            controller.submit()
            assertEquals(AppMessage.InvalidCoordinates, controller.state.value.message)
            assertEquals(0, postCalls)

            controller.openPinPicker()
            controller.pickCoordinates(Coordinates(0.0, 0.0))
            controller.closePinPicker()
            assertEquals("0.0", controller.state.value.draft.latitude)
            assertEquals("0.0", controller.state.value.draft.longitude)
            controller.submit()
            controller.submit()
            advanceUntilIdle()
            assertTrue(controller.state.value.submissionUnknown)
            assertEquals(AppMessage.SubmissionUnknown, controller.state.value.message)
            assertEquals("試験", controller.state.value.draft.title)
            controller.submit()
            advanceUntilIdle()
            assertEquals(1, postCalls)

            controller.checkMap()
            advanceUntilIdle()
            assertEquals(CatalogStatus.Unplottable, controller.state.value.catalog)
            assertFalse(controller.state.value.submissionUnknown)
            controller.openDraft()
            assertEquals("試験", controller.state.value.draft.title)
            controller.submit()
            advanceUntilIdle()
            assertEquals(2, postCalls)
            assertEquals(CatalogStatus.Failed, controller.state.value.catalog)
            assertEquals(11L, controller.state.value.savedId)
            assertNull(controller.state.value.selectedId)
            assertEquals("fixture", keys.load("first"))

            controller.refresh()
            advanceUntilIdle()
            assertEquals(11L, controller.state.value.selectedId)
            assertEquals("試験", controller.state.value.landmarks.single().title)
            assertEquals(2, postCalls)
        } finally {
            client.close()
        }
    }

    @Test
    fun forbiddenPreservesDraftAndSignOutClearsOnlyThatProfileKey() = runTest {
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    when (request.url.parameters["action"]) {
                        "get_landmarks" -> respond("[]")
                        "create_landmark" -> respond(
                            """{"error":"invalid_or_expired_key"}""",
                            HttpStatusCode.Forbidden,
                        )
                        else -> error("Unexpected action")
                    }
                }
            }
        }
        try {
            val keys = MemoryKeys()
            val controller = AppController(FixtureProfiles, CourseClient(client), keys, this)
            controller.signIn("first", "wrong")
            advanceUntilIdle()
            assertEquals(AppMessage.InvalidCredentials, controller.state.value.message)
            controller.signIn("first", "password")
            advanceUntilIdle()
            assertEquals(AppScreen.Connect, controller.state.value.screen)
            controller.connect("first-key")
            advanceUntilIdle()
            controller.openDraft()
            controller.updateTitle("Original place")
            controller.updateLatitude(" -90 ")
            controller.updateLongitude(" 180 ")
            assertEquals(Coordinates(-90.0, 180.0), controller.confirmCoordinates())
            controller.submit()
            advanceUntilIdle()
            assertEquals(AppScreen.Connect, controller.state.value.screen)
            assertEquals(AppMessage.CourseForbidden, controller.state.value.message)
            assertNull(keys.load("first"))
            assertEquals("Original place", controller.state.value.draft.title)

            controller.connect("replacement")
            advanceUntilIdle()
            assertEquals(AppScreen.Draft, controller.state.value.screen)
            assertEquals("Original place", controller.state.value.draft.title)
            assertEquals("replacement", keys.load("first"))
            keys.save("second", "second-key")
            controller.signOut()
            assertEquals(AppScreen.SignIn, controller.state.value.screen)
            assertNull(keys.load("first"))
            assertEquals("second-key", keys.load("second"))
            assertEquals(LandmarkDraft(), controller.state.value.draft)

            controller.signIn("second", "password")
            advanceUntilIdle()
            assertEquals(AppScreen.Map, controller.state.value.screen)
            assertEquals(LandmarkDraft(), controller.state.value.draft)
            controller.signOut()
            controller.signIn("first", "password")
            advanceUntilIdle()
            assertEquals(AppScreen.Connect, controller.state.value.screen)
            assertTrue(controller.state.value.landmarks.isEmpty())
        } finally {
            client.close()
        }
    }

    @Test
    fun lateCourseResultCannotStoreCredentialsAfterSignOut() = runTest {
        val releaseOldRequest = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine) {
            followRedirects = false
            engine {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    if (request.url.parameters["key"] == "old-key") releaseOldRequest.await()
                    respond("[]")
                }
            }
        }
        try {
            val keys = MemoryKeys()
            val controller = AppController(FixtureProfiles, CourseClient(client), keys, this)
            controller.signIn("first", "password")
            advanceUntilIdle()
            controller.connect("old-key")
            runCurrent()
            assertTrue(controller.state.value.busy)
            controller.signOut()
            controller.signIn("second", "password")
            advanceUntilIdle()
            controller.connect("new-key")
            advanceUntilIdle()
            releaseOldRequest.complete(Unit)
            advanceUntilIdle()
            assertEquals(AppScreen.Map, controller.state.value.screen)
            assertNull(keys.load("first"))
            assertEquals("new-key", keys.load("second"))
        } finally {
            releaseOldRequest.complete(Unit)
            client.close()
        }
    }

    private object FixtureProfiles : LocalProfiles {
        override suspend fun register(username: String, password: String) = ProfileRegistration.Created

        override suspend fun signIn(username: String, password: String): String? =
            username.takeIf { password == "password" && it in setOf("first", "second") }
    }

    private class MemoryKeys : CourseKeyStore {
        private val keys = mutableMapOf<String, String>()

        override fun load(profileId: String): String? = keys[profileId]

        override fun save(profileId: String, key: String) {
            keys[profileId] = key
        }

        override fun remove(profileId: String) {
            keys.remove(profileId)
        }
    }
}
