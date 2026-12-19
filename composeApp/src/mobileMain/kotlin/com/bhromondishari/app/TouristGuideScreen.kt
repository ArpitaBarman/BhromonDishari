package com.bhromondishari.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.bhromondishari.app.resources.*
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val countryCamera = MapCamera(Coordinates(23.85, 90.32), zoom = 5.7)
private data class NearbyOrigin(val coordinates: Coordinates, val isMapCenter: Boolean)
private enum class LocationStatus { Loading, Denied, Unavailable }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TouristGuide(onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<SpotCategory?>(null) }
    var origin by remember { mutableStateOf<NearbyOrigin?>(null) }
    var locationStatus by remember { mutableStateOf<LocationStatus?>(null) }
    var showMap by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(countryCamera) }
    var tileError by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var highlightedId by remember { mutableStateOf<Long?>(null) }

    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    val results = remember(query, category, origin) { findTouristSpots(query, category, origin?.coordinates) }
    val selected = results.firstOrNull { it.spot.id == selectedId }
    val requestLocation = rememberLocationRequester { result ->
        locationStatus = when (result) {
            is LocationResult.Found -> {
                origin = NearbyOrigin(result.point, isMapCenter = false)
                camera = MapCamera(result.point, zoom = 12.0)
                showMap = false
                null
            }
            LocationResult.Denied -> LocationStatus.Denied
            LocationResult.Unavailable -> LocationStatus.Unavailable
        }
    }
    LaunchedEffect(query, category, origin) { listState.scrollToItem(0) }

    val goBack = {
        when {
            selected != null -> selectedId = null
            showMap -> showMap = false
            else -> onClose()
        }
    }
    BackHandler(onBack = goBack)

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextButton(onClick = goBack) { Text(stringResource(Res.string.back)) }
            Text(
                stringResource(Res.string.tourist_spots),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
            )
            if (selected == null) {
                OutlinedButton(onClick = {
                    focus.clearFocus()
                    showMap = !showMap
                }) {
                    Text(stringResource(if (showMap) Res.string.view_list else Res.string.view_map))
                }
            }
        }
        HorizontalDivider()

        if (selected != null) {
            TouristDetails(selected) {
                camera = MapCamera(selected.spot.coordinates, zoom = 14.0)
                highlightedId = selected.spot.id
                selectedId = null
                showMap = true
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.search_tourist_spots)) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { TextButton(onClick = { query = "" }) { Text(stringResource(Res.string.clear)) } }
                    } else null,
                    singleLine = true,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryFilter(category, onSelect = {
                        focus.clearFocus()
                        category = it
                    })
                    Button(
                        enabled = locationStatus != LocationStatus.Loading,
                        onClick = {
                            focus.clearFocus()
                            origin = null
                            locationStatus = LocationStatus.Loading
                            requestLocation()
                        },
                    ) { Text(stringResource(Res.string.near_me)) }
                    if (showMap) {
                        OutlinedButton(
                            enabled = locationStatus != LocationStatus.Loading,
                            onClick = {
                                focus.clearFocus()
                                locationStatus = null
                                origin = NearbyOrigin(camera.center, isMapCenter = true)
                                showMap = false
                            },
                        ) { Text(stringResource(Res.string.use_map_center)) }
                    }
                }
                val locationLabel = when (locationStatus) {
                    LocationStatus.Loading -> Res.string.locating
                    LocationStatus.Denied -> Res.string.location_denied
                    LocationStatus.Unavailable -> Res.string.location_unavailable
                    null -> null
                }
                locationLabel?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall)
                }
                origin?.let { current ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(
                                if (current.isMapCenter) Res.string.nearest_map_center else Res.string.nearest_location,
                            ),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { origin = null }) {
                            Text(stringResource(Res.string.clear_distance_sort))
                        }
                    }
                }
            }

            if (showMap) {
                val markers = remember(results) { results.map { MapMarker(it.spot.id, it.spot.coordinates) } }
                if (results.isEmpty() || tileError) {
                    Text(
                        stringResource(if (results.isEmpty()) Res.string.no_tourist_spots else Res.string.guide_map_error),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                PlatformMap(
                    markers = markers,
                    selectedId = highlightedId,
                    draftPoint = null,
                    picking = false,
                    camera = camera,
                    onCameraChange = { camera = it },
                    onMarkerClick = { id ->
                        focus.clearFocus()
                        highlightedId = id
                        selectedId = id
                    },
                    onPointClick = {},
                    onTileError = { tileError = it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                MapAttribution()
            } else {
                Text(
                    if (results.isEmpty()) stringResource(Res.string.no_tourist_spots)
                    else pluralStringResource(Res.plurals.tourist_result_count, results.size, results.size),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(results, key = { it.spot.id }) { result ->
                        TouristListItem(result) {
                            focus.clearFocus()
                            selectedId = result.spot.id
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilter(selected: SpotCategory?, onSelect: (SpotCategory?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(stringResource(selected?.label() ?: Res.string.all_categories))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (category in listOf(null) + SpotCategory.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(category?.label() ?: Res.string.all_categories)) },
                    onClick = {
                        expanded = false
                        onSelect(category)
                    },
                )
            }
        }
    }
}

@Composable
private fun TouristListItem(result: TouristResult, onClick: () -> Unit) {
    val spot = result.spot
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(spot.name, style = MaterialTheme.typography.titleMedium)
                Text(spot.banglaName, style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(Res.string.tourist_list_location, spot.district, stringResource(spot.category.label())),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            result.distanceMeters?.let {
                Text(distanceLabel(it), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun TouristDetails(result: TouristResult, onShowMap: () -> Unit) {
    val spot = result.spot
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(spot.name, style = MaterialTheme.typography.headlineMedium)
        Text(spot.banglaName, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(Res.string.tourist_detail_location, spot.district, spot.division))
        Text(stringResource(spot.category.label()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        result.distanceMeters?.let { Text(stringResource(Res.string.straight_line_distance, distanceLabel(it))) }
        spot.arrivalNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        DirectionsButton(spot.arrivalCoordinates)
        OutlinedButton(onClick = onShowMap, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.show_on_map))
        }
    }
}

private fun SpotCategory.label() = when (this) {
    SpotCategory.Heritage -> Res.string.category_heritage
    SpotCategory.Museum -> Res.string.category_museum
    SpotCategory.Nature -> Res.string.category_nature
    SpotCategory.Waterfront -> Res.string.category_waterfront
    SpotCategory.Faith -> Res.string.category_faith
}

@Composable
private fun distanceLabel(meters: Double): String {
    val roundedMeters = meters.roundToInt()
    if (roundedMeters < 1_000) return stringResource(Res.string.distance_meters, roundedMeters)
    val tenthsOfKm = (meters / 100).roundToInt()
    return stringResource(Res.string.distance_km, tenthsOfKm / 10, tenthsOfKm % 10)
}
