package com.bhromondishari.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bhromondishari.app.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MapWorkspace(
    state: AppState,
    controller: AppController,
    camera: MapCamera,
    onCameraChange: (MapCamera) -> Unit,
    onPickPhoto: () -> Unit,
    onExplore: () -> Unit,
) {
    var tileError by remember { mutableStateOf(false) }
    val selected = state.landmarks.firstOrNull { it.id == state.selectedId }
    val markers = remember(state.landmarks) { state.landmarks.map { MapMarker(it.id, it.coordinates) } }
    val onMap = state.screen == AppScreen.Map
    val picking = state.screen == AppScreen.PickPin
    val focus = LocalFocusManager.current
    val applyCoordinates = {
        focus.clearFocus()
        controller.confirmCoordinates()?.let { point -> onCameraChange(camera.copy(center = point)) }
        Unit
    }

    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader(state, controller, onExplore)
        HorizontalDivider()
        if (onMap) {
            CatalogNotices(state, onRefresh = controller::refresh)
        }
        if (tileError) {
            Notice(stringResource(Res.string.tile_error))
        }

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val sidePanel = maxWidth >= 620.dp && maxWidth > maxHeight
            val portraitPanelHeight = maxHeight * 0.60f
            val showPanel = !onMap || selected != null

            val panel: @Composable (Modifier) -> Unit = { modifier ->
                Surface(modifier, tonalElevation = 1.dp) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (state.screen) {
                            AppScreen.Draft -> LandmarkForm(state, controller, applyCoordinates, onPickPhoto)
                            AppScreen.PickPin -> PinForm(state, controller, applyCoordinates)
                            else -> selected?.let { LandmarkDetails(it, controller) }
                        }
                    }
                }
            }
            val map: @Composable (Modifier) -> Unit = { modifier ->
                PlatformMap(
                    markers = markers,
                    selectedId = state.selectedId,
                    draftPoint = if (onMap) null else state.draft.pin,
                    picking = picking,
                    camera = camera,
                    onCameraChange = onCameraChange,
                    onMarkerClick = { id -> if (onMap) controller.selectLandmark(id) },
                    onPointClick = controller::pickCoordinates,
                    onTileError = { tileError = it },
                    modifier = modifier,
                )
            }

            if (sidePanel) {
                Row(Modifier.fillMaxSize()) {
                    map(Modifier.weight(1f).fillMaxHeight())
                    if (showPanel) panel(Modifier.width(340.dp).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    map(Modifier.weight(1f).fillMaxWidth())
                    if (showPanel) panel(Modifier.fillMaxWidth().heightIn(max = portraitPanelHeight))
                }
            }
        }

        MapAttribution()
    }
}

@Composable
private fun WorkspaceHeader(state: AppState, controller: AppController, onExplore: () -> Unit) {
    val title = when (state.screen) {
        AppScreen.Draft -> Res.string.add_landmark
        AppScreen.PickPin -> Res.string.pick_pin
        else -> Res.string.app_name
    }
    Surface {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(title),
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when (state.screen) {
                    AppScreen.Draft -> TextButton(onClick = controller::closeDraft, enabled = !state.busy) {
                        Text(stringResource(Res.string.close))
                    }

                    AppScreen.PickPin -> TextButton(onClick = controller::closePinPicker) {
                        Text(stringResource(Res.string.done))
                    }

                    else -> TextButton(onClick = controller::signOut) {
                        Text(stringResource(Res.string.sign_out))
                    }
                }
            }
            if (state.screen == AppScreen.Map) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = controller::openDraft) {
                        val label = if (state.draft != LandmarkDraft()) Res.string.return_to_draft else Res.string.add_landmark
                        Text(stringResource(label))
                    }
                    OutlinedButton(onClick = controller::refresh, enabled = !state.busy) {
                        Text(stringResource(Res.string.refresh))
                    }
                    TextButton(onClick = onExplore) {
                        Text(stringResource(Res.string.tourist_spots))
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogNotices(state: AppState, onRefresh: () -> Unit) {
    val status = when (state.catalog) {
        CatalogStatus.Loading -> Res.string.loading_landmarks
        CatalogStatus.Empty -> Res.string.empty_landmarks
        CatalogStatus.Unplottable -> Res.string.unplottable
        CatalogStatus.Failed -> Res.string.course_unavailable
        CatalogStatus.Idle, CatalogStatus.Ready -> null
    }
    status?.let { Notice(stringResource(it)) }
    val saved = state.savedId
    if (saved != null && state.landmarks.none { it.id == saved }) {
        Notice(stringResource(Res.string.saved_waiting, saved.toString()))
    }
    if (state.submissionUnknown) {
        Surface(color = MaterialTheme.colorScheme.errorContainer) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.submission_unknown),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                TextButton(onClick = onRefresh, enabled = !state.busy) {
                    Text(stringResource(Res.string.check_map))
                }
            }
        }
    }
    if (state.message != null &&
        state.message != AppMessage.SubmissionUnknown &&
        (state.message != AppMessage.CourseUnavailable || status != Res.string.course_unavailable)
    ) {
        Notice(stringResource(state.message.label()))
    }
}

@Composable
private fun Notice(message: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            message,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun MapAttribution() {
    val uriHandler = LocalUriHandler.current
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { uriHandler.openUri("https://www.openstreetmap.org/copyright") }) {
                Text(
                    stringResource(Res.string.osm_attribution),
                    style = MaterialTheme.typography.labelMedium,
                    textDecoration = TextDecoration.Underline,
                )
            }
        }
    }
}

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun LandmarkDetails(landmark: Landmark, controller: AppController) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            landmark.title ?: stringResource(Res.string.untitled),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        TextButton(onClick = { controller.selectLandmark(null) }) {
            Text(stringResource(Res.string.close))
        }
    }
    Text(
        stringResource(
            Res.string.coordinates_description,
            landmark.coordinates.latitude.toString(),
            landmark.coordinates.longitude.toString(),
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    DirectionsButton(landmark.coordinates)
    val url = landmark.photoUrl
    if (url != null) {
        val bitmap by produceState<ImageBitmap?>(null, url) {
            value = null
            val bytes = controller.loadPhoto(url)
            if (bytes != null) {
                value = withContext(Dispatchers.Default) {
                    runCatching { bytes.decodeToImageBitmap() }.getOrNull()
                }
            }
        }
        bitmap?.let {
            Image(
                bitmap = it,
                contentDescription = stringResource(Res.string.landmark_photo),
                modifier = Modifier.fillMaxWidth().heightIn(max = 168.dp),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
private fun LandmarkForm(
    state: AppState,
    controller: AppController,
    onApplyCoordinates: () -> Unit,
    onPickPhoto: () -> Unit,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = state.draft.title,
        onValueChange = controller::updateTitle,
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.busy,
        label = { Text(stringResource(Res.string.title)) },
        singleLine = true,
    )
    CoordinateFields(state, controller)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onApplyCoordinates, enabled = !state.busy, modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.use_coordinates))
        }
        OutlinedButton(
            onClick = {
                focus.clearFocus()
                controller.openPinPicker()
            },
            enabled = !state.busy,
            modifier = Modifier.weight(1f),
        ) {
            Text(stringResource(Res.string.pick_pin))
        }
    }

    val photo = state.draft.photo
    Text(
        photo?.fileName ?: stringResource(Res.string.photo_hint),
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onPickPhoto, enabled = !state.busy) {
            Text(stringResource(Res.string.choose_photo))
        }
        if (photo != null) {
            TextButton(onClick = { controller.updatePhoto(null) }, enabled = !state.busy) {
                Text(stringResource(Res.string.remove_photo))
            }
        }
    }

    if (state.submissionUnknown) {
        Message(AppMessage.SubmissionUnknown)
        Text(stringResource(Res.string.unknown_help), style = MaterialTheme.typography.bodySmall)
        Button(onClick = controller::checkMap, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.check_map))
        }
    } else {
        state.message?.let { Message(it) }
        Button(
            onClick = {
                focus.clearFocus()
                controller.submit()
            },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (state.busy) Res.string.submitting else Res.string.submit))
        }
    }
}

@Composable
private fun PinForm(state: AppState, controller: AppController, onApplyCoordinates: () -> Unit) {
    Text(
        stringResource(Res.string.pin_help),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    CoordinateFields(state, controller)
    OutlinedButton(onClick = onApplyCoordinates) { Text(stringResource(Res.string.use_coordinates)) }
    state.message?.let { Message(it) }
}

@Composable
private fun CoordinateFields(state: AppState, controller: AppController) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.draft.latitude,
            onValueChange = controller::updateLatitude,
            label = { Text(stringResource(Res.string.latitude)) },
            modifier = Modifier.weight(1f),
            enabled = !state.busy,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            singleLine = true,
        )
        OutlinedTextField(
            value = state.draft.longitude,
            onValueChange = controller::updateLongitude,
            label = { Text(stringResource(Res.string.longitude)) },
            modifier = Modifier.weight(1f),
            enabled = !state.busy,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            singleLine = true,
        )
    }
}

@Composable
private fun Message(message: AppMessage) {
    Text(
        stringResource(message.label()),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
