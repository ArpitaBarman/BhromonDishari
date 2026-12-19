package com.bhromondishari.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bhromondishari.app.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val appColors = lightColorScheme(
    primary = Color(0xFF006B5B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC5EFDF),
    onPrimaryContainer = Color(0xFF0A3D33),
    background = Color(0xFFF3F6F1),
    onBackground = Color(0xFF172D28),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF172D28),
    surfaceVariant = Color(0xFFE4ECE5),
    onSurfaceVariant = Color(0xFF435650),
    outline = Color(0xFF72847B),
)

private val initialCamera = MapCamera(Coordinates(latitude = 23.81, longitude = 90.41), zoom = 12.0)

@Composable
fun App(controller: AppController) {
    val state by controller.state.collectAsState()
    var camera by remember(state.sessionToken) { mutableStateOf(initialCamera) }
    var exploring by remember(state.sessionToken) { mutableStateOf(false) }
    var photoSession by remember { mutableStateOf<Long?>(null) }
    val launchPhotoPicker = rememberPhotoPicker { result ->
        val launchedFor = photoSession
        photoSession = null
        if (launchedFor == controller.state.value.sessionToken) {
            when (result) {
                PhotoPickerResult.Cancelled -> Unit
                is PhotoPickerResult.Selected -> controller.updatePhoto(result.photo)
                is PhotoPickerResult.Rejected -> controller.photoFailed(result.reason)
            }
        }
    }

    MaterialTheme(colorScheme = appColors) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding(),
            ) {
                if (exploring) {
                    TouristGuide(onClose = { exploring = false })
                } else when (state.screen) {
                    AppScreen.SignIn, AppScreen.Register, AppScreen.Connect -> key(state.screen, state.sessionToken) {
                        AccessScreen(state, controller, onExplore = { exploring = true })
                    }

                    AppScreen.Map, AppScreen.Draft, AppScreen.PickPin -> MapWorkspace(
                        state = state,
                        controller = controller,
                        camera = camera,
                        onCameraChange = { camera = it },
                        onPickPhoto = {
                            if (photoSession == null) {
                                photoSession = state.sessionToken
                                launchPhotoPicker()
                            }
                        },
                        onExplore = { exploring = true },
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessScreen(state: AppState, controller: AppController, onExplore: () -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var courseKey by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val registering = state.screen == AppScreen.Register
    val connecting = state.screen == AppScreen.Connect
    val action = when {
        connecting -> Res.string.connect_course
        registering -> Res.string.register
        else -> Res.string.sign_in
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            Modifier.widthIn(max = 456.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(Res.string.app_name),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(Res.string.app_name_bengali),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 1.dp) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(action), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        stringResource(if (connecting) Res.string.course_key_help else Res.string.local_account_help),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (connecting) {
                        CredentialInput(
                            courseKey, { courseKey = it }, Res.string.course_key,
                            secret = true, enabled = !state.busy,
                        )
                    } else {
                        CredentialInput(
                            username, { username = it }, Res.string.username,
                            secret = false, enabled = !state.busy,
                        )
                        CredentialInput(
                            password, { password = it }, Res.string.password,
                            secret = true, enabled = !state.busy,
                        )
                        if (registering) {
                            CredentialInput(
                                confirmation, { confirmation = it }, Res.string.confirm_password,
                                secret = true, enabled = !state.busy,
                            )
                        }
                    }

                    state.message?.let { Text(stringResource(it.label()), color = MaterialTheme.colorScheme.error) }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.busy,
                        onClick = {
                            focus.clearFocus()
                            when {
                                connecting -> controller.connect(courseKey)
                                registering -> controller.register(username, password, confirmation)
                                else -> controller.signIn(username, password)
                            }
                        },
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.widthIn(max = 18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(stringResource(action))
                        }
                    }
                    TextButton(
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        enabled = !state.busy || connecting,
                        onClick = {
                            when {
                                connecting -> controller.signOut()
                                registering -> controller.showSignIn()
                                else -> controller.showRegister()
                            }
                        },
                    ) {
                        Text(
                            stringResource(
                                when {
                                    connecting -> Res.string.sign_out
                                    registering -> Res.string.back_to_sign_in
                                    else -> Res.string.register
                                }
                            )
                        )
                    }
                }
            }
            if (!registering) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy,
                    onClick = {
                        focus.clearFocus()
                        onExplore()
                    },
                ) {
                    Text(stringResource(Res.string.tourist_spots))
                }
            }
        }
    }
}

@Composable
private fun CredentialInput(
    value: String,
    onChange: (String) -> Unit,
    label: StringResource,
    secret: Boolean,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            autoCorrectEnabled = false,
        ),
        visualTransformation = if (secret) PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}

internal fun AppMessage.label(): StringResource = when (this) {
    AppMessage.BlankCredentials -> Res.string.blank_credentials
    AppMessage.PasswordMismatch -> Res.string.password_mismatch
    AppMessage.UsernameTaken -> Res.string.username_taken
    AppMessage.InvalidCredentials -> Res.string.invalid_credentials
    AppMessage.LocalStorageError -> Res.string.local_storage_error
    AppMessage.KeyRequired -> Res.string.key_required
    AppMessage.CourseForbidden -> Res.string.course_forbidden
    AppMessage.CourseUnavailable -> Res.string.course_unavailable
    AppMessage.InvalidTitle -> Res.string.invalid_title
    AppMessage.InvalidCoordinates -> Res.string.invalid_coordinates
    AppMessage.PhotoUnsupported -> Res.string.photo_unsupported
    AppMessage.PhotoTooLarge -> Res.string.photo_too_large
    AppMessage.PhotoUnreadable -> Res.string.photo_unreadable
    AppMessage.SubmissionRejected -> Res.string.submission_rejected
    AppMessage.SubmissionUnknown -> Res.string.submission_unknown
}
