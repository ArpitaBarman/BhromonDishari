@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.bhromondishari.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.window.ComposeUIViewController
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import com.bhromondishari.app.db.ProfileDatabase
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Foundation.getBytes
import platform.UIKit.UIViewController

internal val LocalIosBridge = staticCompositionLocalOf<IosNativeBridge> {
    error("The iOS host must provide its native bridge")
}

fun MainViewController(
    nativeBridge: IosNativeBridge,
    databaseDirectory: String,
): UIViewController {
    val driver = NativeSqliteDriver(
        schema = ProfileDatabase.Schema,
        name = "profiles.db",
        onConfiguration = { config ->
            config.copy(extendedConfig = config.extendedConfig.copy(basePath = databaseDirectory))
        },
    )
    val client = HttpClient(Darwin) {
        followRedirects = false
        expectSuccess = false
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val controller = AppController(
        profiles = ProfileRepository(ProfileDatabase(driver), IosPasswordSecurity(nativeBridge)),
        course = CourseClient(client),
        keys = IosCourseKeyStore(nativeBridge),
        scope = scope,
    )
    return ComposeUIViewController {
        DisposableEffect(Unit) {
            onDispose {
                scope.cancel()
                client.close()
                driver.close()
            }
        }
        CompositionLocalProvider(LocalIosBridge provides nativeBridge) {
            App(controller)
        }
    }
}

private class IosPasswordSecurity(private val bridge: IosNativeBridge) : PasswordSecurity {
    override fun normalizeUsername(username: String) = bridge.normalizeUsername(username)
    override fun randomSalt(): ByteArray = checkNotNull(bridge.randomSalt()).asByteArray()
    override fun newProfileId() = bridge.newProfileId()
    override fun currentTimeMillis() = bridge.currentTimeMillis()

    override fun passwordVerifier(password: String, salt: ByteArray, iterations: Int): ByteArray =
        checkNotNull(bridge.passwordVerifier(password, salt.asData(), iterations)).asByteArray()
}

private class IosCourseKeyStore(private val bridge: IosNativeBridge) : CourseKeyStore {
    override fun load(profileId: String) = bridge.loadCourseKey(profileId)

    override fun save(profileId: String, key: String) {
        check(bridge.saveCourseKey(profileId, key)) { "Unable to save course access" }
    }

    override fun remove(profileId: String) {
        check(bridge.removeCourseKey(profileId)) { "Unable to clear course access" }
    }
}

internal fun NSData.asByteArray(): ByteArray = ByteArray(length.toInt()).also { bytes ->
    if (bytes.isNotEmpty()) {
        bytes.usePinned { pinned -> getBytes(pinned.addressOf(0), length) }
    }
}

private fun ByteArray.asData(): NSData = usePinned { pinned ->
    NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
}
