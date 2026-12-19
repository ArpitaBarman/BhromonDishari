package com.bhromondishari.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.bhromondishari.app.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DirectionsButton(destination: Coordinates) {
    val uriHandler = LocalUriHandler.current
    var choosingMode by remember(destination) { mutableStateOf(false) }
    var failed by remember(destination) { mutableStateOf(false) }

    Button(onClick = { choosingMode = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(Res.string.directions))
    }
    if (failed) {
        Text(stringResource(Res.string.directions_unavailable), color = MaterialTheme.colorScheme.error)
    }
    if (choosingMode) {
        AlertDialog(
            onDismissRequest = { choosingMode = false },
            title = { Text(stringResource(Res.string.directions)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(Res.string.directions_origin))
                    for (mode in TravelMode.entries) {
                        val label = when (mode) {
                            TravelMode.Driving -> Res.string.travel_driving
                            TravelMode.Walking -> Res.string.travel_walking
                            TravelMode.Transit -> Res.string.travel_transit
                        }
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                choosingMode = false
                                failed = runCatching {
                                    uriHandler.openUri(directionsUrl(destination, mode))
                                }.isFailure
                            },
                        ) {
                            Text(stringResource(label))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingMode = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}
