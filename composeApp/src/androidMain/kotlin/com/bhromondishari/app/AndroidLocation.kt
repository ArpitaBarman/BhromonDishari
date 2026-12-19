package com.bhromondishari.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal actual fun rememberLocationRequester(onResult: (LocationResult) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val readLocation = {
        scope.launch {
            val result = context.readCurrentLocation()
            latestResult.value(result)
        }
        Unit
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.hasLocationPermission()) readLocation() else latestResult.value(LocationResult.Denied)
    }
    return {
        if (context.hasLocationPermission()) readLocation()
        else permission.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
    }
}

private fun Context.hasLocationPermission(): Boolean =
    checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED ||
        checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

@SuppressLint("MissingPermission")
private suspend fun Context.readCurrentLocation(): LocationResult {
    if (!hasLocationPermission()) return LocationResult.Denied
    val manager = getSystemService(LocationManager::class.java) ?: return LocationResult.Unavailable
    val providers = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .filter { it in manager.allProviders && manager.isProviderEnabled(it) }
    if (providers.isEmpty()) return LocationResult.Unavailable

    val executor = ContextCompat.getMainExecutor(this)
    val point = withTimeoutOrNull(12_000) {
        callbackFlow<Coordinates?> {
            val signals = providers.associateWith { CancellationSignal() }
            for ((provider, signal) in signals) {
                try {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, executor) { location ->
                        val coordinates = location?.let { Coordinates(it.latitude, it.longitude) }
                        trySend(coordinates?.takeIf(Coordinates::isValid))
                    }
                } catch (_: SecurityException) {
                    trySend(null)
                } catch (_: IllegalArgumentException) {
                    trySend(null)
                }
            }
            awaitClose { signals.values.forEach(CancellationSignal::cancel) }
        }.take(providers.size).firstOrNull { it != null }
    }
    return when {
        point != null -> LocationResult.Found(point)
        !hasLocationPermission() -> LocationResult.Denied
        else -> LocationResult.Unavailable
    }
}
