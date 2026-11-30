package com.bhromondishari.app

import android.graphics.Color
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.tile.TileOperation

@Composable
actual fun PlatformMap(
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
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val cameraChanged by rememberUpdatedState(onCameraChange)
    val markerClicked by rememberUpdatedState(onMarkerClick)
    val pointClicked by rememberUpdatedState(onPointClick)
    val tileErrorChanged by rememberUpdatedState(onTileError)
    val binding = remember(context, lifecycle) {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(CameraPosition.Builder().target(camera.center.toLatLng()).zoom(camera.zoom).build())
            .textureMode(true)
            .foregroundLoadColor(Color.TRANSPARENT)
            .logoEnabled(false)
            .attributionEnabled(false)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .setPrefetchZoomDelta(0)
        AndroidMapBinding(
            view = MapView(context, options),
            initialCamera = camera,
            onCameraChange = { cameraChanged(it) },
            onMarkerClick = { markerClicked(it) },
            onPointClick = { pointClicked(it) },
            onTileError = { tileErrorChanged(it) },
        )
    }
    DisposableEffect(binding, lifecycle) {
        binding.attach()
        lifecycle.addObserver(binding)
        onDispose {
            lifecycle.removeObserver(binding)
            binding.close()
        }
    }
    SideEffect {
        binding.update(Markers(landmarks, selectedId, draftPoint), picking, camera)
    }
    key(binding) {
        AndroidView(factory = { binding.view }, modifier = modifier)
    }
}

private class AndroidMapBinding(
    val view: MapView,
    initialCamera: MapCamera,
    private val onCameraChange: (MapCamera) -> Unit,
    private val onMarkerClick: (Long) -> Unit,
    private val onPointClick: (Coordinates) -> Unit,
    private val onTileError: (Boolean) -> Unit,
) : DefaultLifecycleObserver {
    private var map: MapLibreMap? = null
    private var source: GeoJsonSource? = null
    private var markers = Markers(emptyList(), null, null)
    private var picking = false
    private var camera = initialCamera
    private var started = false
    private var resumed = false
    private var closed = false
    private var styleFailed = false
    private var tileWarning: Boolean? = null
    private val connectivity = checkNotNull(view.context.getSystemService(ConnectivityManager::class.java))
    private var offline = false
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            view.post { updateNetworkState() }
        }

        override fun onLost(network: Network) {
            view.post { updateNetworkState() }
        }
    }
    private val failedTiles = mutableSetOf<Tile>()

    fun attach() {
        view.onCreate(null)
        view.addOnDidFailLoadingMapListener {
            styleFailed = true
            reportTileWarning()
        }
        view.addOnTileActionListener { operation, x, y, z, wrap, _, sourceId ->
            if (sourceId == BasemapSource) {
                val changed = when (operation) {
                    TileOperation.Error -> failedTiles.add(Tile(x, y, z, wrap))
                    TileOperation.EndParse -> failedTiles.remove(Tile(x, y, z, wrap))
                    else -> false
                }
                if (changed) reportTileWarning()
            }
        }
        view.getMapAsync { readyMap ->
            if (closed) return@getMapAsync
            map = readyMap
            moveCamera(readyMap)
            readyMap.addOnCameraMoveStartedListener {
                failedTiles.clear()
                reportTileWarning()
            }
            readyMap.addOnCameraIdleListener {
                readyMap.cameraPosition.target?.let { target ->
                    val updated = MapCamera(target.toCoordinates(), readyMap.cameraPosition.zoom)
                    if (updated != camera) {
                        camera = updated
                        onCameraChange(updated)
                    }
                }
            }
            readyMap.addOnMapClickListener { point ->
                if (picking) {
                    onPointClick(point.toCoordinates())
                    true
                } else {
                    val pixel = readyMap.projection.toScreenLocation(point)
                    val margin = 12 * view.resources.displayMetrics.density
                    val area = RectF(pixel.x - margin, pixel.y - margin, pixel.x + margin, pixel.y + margin)
                    val id = readyMap.queryRenderedFeatures(area, MarkerLayer)
                        .firstNotNullOfOrNull { it.getStringProperty("landmarkId")?.toLongOrNull() }
                    id?.let(onMarkerClick)
                    id != null
                }
            }
            readyMap.setStyle(Style.Builder().fromJson(MapStyle)) { style ->
                if (closed) return@setStyle
                source = style.getSourceAs<GeoJsonSource>(MarkerSource)
                source?.setGeoJson(markers.geoJson())
            }
        }
    }

    fun update(markers: Markers, picking: Boolean, camera: MapCamera) {
        this.picking = picking
        if (this.markers != markers) {
            this.markers = markers
            source?.setGeoJson(markers.geoJson())
        }
        if (this.camera != camera) {
            this.camera = camera
            map?.let(::moveCamera)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        view.onStart()
        started = true
        connectivity.registerDefaultNetworkCallback(networkCallback)
        updateNetworkState()
    }

    override fun onResume(owner: LifecycleOwner) {
        view.onResume()
        resumed = true
    }

    override fun onPause(owner: LifecycleOwner) = pause()

    override fun onStop(owner: LifecycleOwner) = stop()

    override fun onDestroy(owner: LifecycleOwner) = close()

    fun close() {
        if (closed) return
        closed = true
        pause()
        stop()
        view.onDestroy()
        map = null
        source = null
    }

    private fun pause() {
        if (resumed) {
            view.onPause()
            resumed = false
        }
    }

    private fun stop() {
        if (started) {
            started = false
            connectivity.unregisterNetworkCallback(networkCallback)
            view.onStop()
        }
    }

    private fun moveCamera(map: MapLibreMap) {
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(camera.center.toLatLng(), camera.zoom))
    }

    private fun updateNetworkState() {
        if (!started || closed) return
        val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
        offline = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true
        reportTileWarning()
    }

    private fun reportTileWarning() {
        val failed = offline || styleFailed || failedTiles.isNotEmpty()
        if (!closed && tileWarning != failed) {
            tileWarning = failed
            onTileError(failed)
        }
    }
}

private fun Coordinates.toLatLng(): LatLng = LatLng(latitude, longitude)

private fun LatLng.toCoordinates(): Coordinates = Coordinates(latitude, wrap().longitude)

private data class Tile(val x: Int, val y: Int, val zoom: Int, val wrap: Int)

private data class Markers(
    val landmarks: List<Landmark>,
    val selectedId: Long?,
    val draft: Coordinates?,
) {
    fun geoJson(): String = buildJsonObject {
        put("type", "FeatureCollection")
        putJsonArray("features") {
            for (landmark in landmarks) {
                val id = landmark.id.toString()
                add(marker(landmark.coordinates, id, landmark.id == selectedId, isDraft = false))
            }
            draft?.let { add(marker(it, "draft", selected = false, isDraft = true)) }
        }
    }.toString()

    private fun marker(point: Coordinates, id: String, selected: Boolean, isDraft: Boolean) = buildJsonObject {
        put("type", "Feature")
        put("id", id)
        putJsonObject("geometry") {
            put("type", "Point")
            putJsonArray("coordinates") {
                add(point.longitude)
                add(point.latitude)
            }
        }
        putJsonObject("properties") {
            put("landmarkId", id)
            put("selected", selected)
            put("draft", isDraft)
        }
    }
}

private const val BasemapSource = "osm"
private const val MarkerSource = "course-markers"
private const val MarkerLayer = "landmarks"

private val MapStyle = """
    {
      "version": 8,
      "sources": {
        "osm": {
          "type": "raster",
          "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
          "tileSize": 256,
          "maxzoom": 19,
          "attribution": "© OpenStreetMap contributors"
        },
        "course-markers": {
          "type": "geojson",
          "data": {"type":"FeatureCollection","features":[]}
        }
      },
      "layers": [
        {"id":"background","type":"background","paint":{"background-color":"#dce7e4"}},
        {"id":"basemap","type":"raster","source":"osm"},
        {
          "id": "landmarks",
          "type": "circle",
          "source": "course-markers",
          "paint": {
            "circle-radius": ["case", ["get", "draft"], 12, ["get", "selected"], 11, 8],
            "circle-color": ["case", ["get", "draft"], "#c1483b", ["get", "selected"], "#103d51", "#047b71"],
            "circle-stroke-width": 3,
            "circle-stroke-color": "#ffffff"
          }
        }
      ]
    }
""".trimIndent()