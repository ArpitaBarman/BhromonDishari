@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.bhromondishari.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import platform.Foundation.NSData
import platform.UIKit.UIView

interface IosNativeBridge {
    fun normalizeUsername(username: String): String
    fun randomSalt(): NSData?
    fun newProfileId(): String
    fun currentTimeMillis(): Long
    fun passwordVerifier(password: String, salt: NSData, iterations: Int): NSData?
    fun loadCourseKey(profileId: String): String?
    fun saveCourseKey(profileId: String, key: String): Boolean
    fun removeCourseKey(profileId: String): Boolean

    fun createMap(callbacks: IosMapCallbacks): UIView
    fun updateMap(
        view: UIView,
        markers: List<MapMarker>,
        selectedId: Long?,
        draftPoint: Coordinates?,
        picking: Boolean,
        camera: MapCamera,
    )
    fun releaseMap(view: UIView)
    fun pickPhoto(callback: IosPhotoCallback)
    fun requestLocation(callback: IosLocationCallback)
    fun cancelLocationRequest()
}

interface IosMapCallbacks {
    fun cameraChanged(latitude: Double, longitude: Double, zoom: Double)
    fun markerSelected(id: Long)
    fun pointSelected(latitude: Double, longitude: Double)
    fun tileErrorChanged(failed: Boolean)
}

interface IosPhotoCallback {
    fun cancelled()
    fun selected(fileName: String, mimeType: String, data: NSData)
    fun rejectUnsupported()
    fun rejectTooLarge()
    fun rejectUnreadable()
}

interface IosLocationCallback {
    fun found(latitude: Double, longitude: Double)
    fun denied()
    fun unavailable()
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun PlatformMap(
    markers: List<MapMarker>,
    selectedId: Long?,
    draftPoint: Coordinates?,
    picking: Boolean,
    camera: MapCamera,
    onCameraChange: (MapCamera) -> Unit,
    onMarkerClick: (Long) -> Unit,
    onPointClick: (Coordinates) -> Unit,
    onTileError: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val bridge = LocalIosBridge.current
    val cameraChange = rememberUpdatedState(onCameraChange)
    val markerClick = rememberUpdatedState(onMarkerClick)
    val pointClick = rememberUpdatedState(onPointClick)
    val tileError = rememberUpdatedState(onTileError)

    UIKitView(
        factory = {
            bridge.createMap(object : IosMapCallbacks {
                override fun cameraChanged(latitude: Double, longitude: Double, zoom: Double) =
                    cameraChange.value(MapCamera(Coordinates(latitude, longitude), zoom))

                override fun markerSelected(id: Long) = markerClick.value(id)

                override fun pointSelected(latitude: Double, longitude: Double) =
                    pointClick.value(Coordinates(latitude, longitude))

                override fun tileErrorChanged(failed: Boolean) = tileError.value(failed)
            })
        },
        modifier = modifier,
        update = { view ->
            bridge.updateMap(view, markers, selectedId, draftPoint, picking, camera)
        },
        onRelease = bridge::releaseMap,
        properties = UIKitInteropProperties(
            interactionMode = UIKitInteropInteractionMode.NonCooperative,
        ),
    )
}

@Composable
internal actual fun rememberLocationRequester(onResult: (LocationResult) -> Unit): () -> Unit {
    val bridge = LocalIosBridge.current
    val latestResult = rememberUpdatedState(onResult)
    DisposableEffect(bridge) {
        onDispose { bridge.cancelLocationRequest() }
    }
    return {
        bridge.requestLocation(object : IosLocationCallback {
            override fun found(latitude: Double, longitude: Double) {
                val point = Coordinates(latitude, longitude)
                if (point.isValid) latestResult.value(LocationResult.Found(point)) else unavailable()
            }

            override fun denied() = latestResult.value(LocationResult.Denied)

            override fun unavailable() = latestResult.value(LocationResult.Unavailable)
        })
    }
}

@Composable
actual fun rememberPhotoPicker(onResult: (PhotoPickerResult) -> Unit): () -> Unit {
    val bridge = LocalIosBridge.current
    val latestResult = rememberUpdatedState(onResult)
    val picker = remember(bridge) { IosPhotoPicker(bridge) }
    DisposableEffect(picker) {
        onDispose { picker.dispose() }
    }
    return { picker.pick(latestResult.value) }
}

private class IosPhotoPicker(private val bridge: IosNativeBridge) {
    private var active = true

    fun dispose() {
        active = false
    }

    fun pick(onResult: (PhotoPickerResult) -> Unit) {
        bridge.pickPhoto(object : IosPhotoCallback {
            private fun deliver(result: PhotoPickerResult) {
                if (active) onResult(result)
            }

            override fun cancelled() = deliver(PhotoPickerResult.Cancelled)

            override fun selected(fileName: String, mimeType: String, data: NSData) {
                if (data.length > MaxLandmarkPhotoBytes.toULong()) {
                    rejectTooLarge()
                } else {
                    deliver(PhotoPickerResult.Selected(LandmarkPhoto(fileName, mimeType, data.asByteArray())))
                }
            }

            override fun rejectUnsupported() =
                deliver(PhotoPickerResult.Rejected(PhotoRejection.UNSUPPORTED))

            override fun rejectTooLarge() =
                deliver(PhotoPickerResult.Rejected(PhotoRejection.TOO_LARGE))

            override fun rejectUnreadable() =
                deliver(PhotoPickerResult.Rejected(PhotoRejection.UNREADABLE))
        })
    }
}
