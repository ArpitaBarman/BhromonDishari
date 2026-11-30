package com.bhromondishari.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

data class MapCamera(val center: Coordinates, val zoom: Double)

sealed interface PhotoPickerResult {
    data object Cancelled : PhotoPickerResult
    data class Selected(val photo: LandmarkPhoto) : PhotoPickerResult
    data class Rejected(val reason: PhotoRejection) : PhotoPickerResult
}

@Composable
expect fun PlatformMap(
    landmarks: List<Landmark>,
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
