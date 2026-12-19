package com.bhromondishari.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

data class MapCamera(val center: Coordinates, val zoom: Double)

data class MapMarker(val id: Long, val coordinates: Coordinates)

sealed interface PhotoPickerResult {
    data object Cancelled : PhotoPickerResult
    data class Selected(val photo: LandmarkPhoto) : PhotoPickerResult
    data class Rejected(val reason: PhotoRejection) : PhotoPickerResult
}

@Composable
expect fun PlatformMap(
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
)

@Composable
expect fun rememberPhotoPicker(onResult: (PhotoPickerResult) -> Unit): () -> Unit

internal sealed interface LocationResult {
    data class Found(val point: Coordinates) : LocationResult
    data object Denied : LocationResult
    data object Unavailable : LocationResult
}

@Composable
internal expect fun rememberLocationRequester(onResult: (LocationResult) -> Unit): () -> Unit
