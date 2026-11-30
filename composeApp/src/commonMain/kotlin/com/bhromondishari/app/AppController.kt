package com.bhromondishari.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppScreen { SignIn, Register, Connect, Map, Draft, PickPin }

enum class CatalogStatus { Idle, Loading, Ready, Empty, Unplottable, Failed }

enum class AppMessage {
    BlankCredentials,
    PasswordMismatch,
    UsernameTaken,
    InvalidCredentials,
    LocalStorageError,
    KeyRequired,
    CourseForbidden,
    CourseUnavailable,
    InvalidTitle,
    InvalidCoordinates,
    PhotoUnsupported,
    PhotoTooLarge,
    PhotoUnreadable,
    SubmissionRejected,
    SubmissionUnknown,
}

data class LandmarkDraft(
    val title: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val photo: LandmarkPhoto? = null,
    val pin: Coordinates? = null,
)

data class AppState(
    val screen: AppScreen = AppScreen.SignIn,
    val busy: Boolean = false,
    val message: AppMessage? = null,
    val landmarks: List<Landmark> = emptyList(),
    val catalog: CatalogStatus = CatalogStatus.Idle,
    val draft: LandmarkDraft = LandmarkDraft(),
    val selectedId: Long? = null,
    val savedId: Long? = null,
    val submissionUnknown: Boolean = false,
    val sessionToken: Long = 0,
)

/** Called on the UI dispatcher. Profile KDF and SQLite operations use a background dispatcher. */
class AppController(
    private val profiles: LocalProfiles,
    private val course: CourseClient,
    private val keys: CourseKeyStore,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = mutableState.asStateFlow()

    private var profileId: String? = null
    private var activeKey: String? = null
    private var reconnectScreen = AppScreen.Map
    private var operation: Job? = null

    fun showRegister() {
        if (!canActOn(AppScreen.SignIn)) return
        mutableState.update { it.copy(screen = AppScreen.Register, message = null) }
    }

    fun showSignIn() {
        if (!canActOn(AppScreen.Register)) return
        mutableState.update { it.copy(screen = AppScreen.SignIn, message = null) }
    }

    fun register(username: String, password: String, confirmation: String) {
        if (!canActOn(AppScreen.Register)) return
        when {
            username.isBlank() || password.isBlank() -> showMessage(AppMessage.BlankCredentials)
            password != confirmation -> showMessage(AppMessage.PasswordMismatch)
            else -> start {
                val result = profiles.register(username, password)
                currentCoroutineContext().ensureActive()
                when (result) {
                    ProfileRegistration.Created -> mutableState.update {
                        it.copy(screen = AppScreen.SignIn, message = null)
                    }
                    ProfileRegistration.UsernameTaken -> showMessage(AppMessage.UsernameTaken)
                }
            }
        }
    }

    fun signIn(username: String, password: String) {
        if (!canActOn(AppScreen.SignIn)) return
        if (username.isBlank() || password.isBlank()) {
            showMessage(AppMessage.InvalidCredentials)
            return
        }
        start {
            val id = profiles.signIn(username, password)
            currentCoroutineContext().ensureActive()
            if (id == null) {
                showMessage(AppMessage.InvalidCredentials)
                return@start
            }

            profileId = id
            mutableState.update { it.copy(screen = AppScreen.Connect) }
            val savedKey = keys.load(id)
            if (!savedKey.isNullOrBlank()) {
                activeKey = savedKey
                mutableState.update { it.copy(screen = AppScreen.Map) }
                refreshCatalog(savedKey)
            }
        }
    }

    fun connect(key: String) {
        if (!canActOn(AppScreen.Connect)) return
        val id = profileId ?: return
        val candidate = key.trim()
        if (candidate.isEmpty()) {
            showMessage(AppMessage.KeyRequired)
            return
        }
        start {
            val result = course.list(candidate)
            currentCoroutineContext().ensureActive()
            when (result) {
                is CourseResult.Success -> {
                    keys.save(id, candidate)
                    activeKey = candidate
                    applyCatalog(result.value, reconnectScreen)
                }
                CourseResult.Forbidden -> invalidateCourseKey()
                else -> showMessage(AppMessage.CourseUnavailable)
            }
        }
    }

    fun signOut() {
        val id = profileId ?: return
        operation?.cancel()
        val session = state.value.sessionToken + 1
        mutableState.update { it.copy(busy = false, sessionToken = session) }
        try {
            keys.remove(id)
        } catch (_: Exception) {
            if (state.value.catalog == CatalogStatus.Loading) {
                mutableState.update { it.copy(catalog = CatalogStatus.Failed) }
            }
            showMessage(AppMessage.LocalStorageError)
            return
        }
        profileId = null
        activeKey = null
        reconnectScreen = AppScreen.Map
        mutableState.value = AppState(sessionToken = session)
    }

    fun refresh() {
        if (!canActOn(AppScreen.Map)) return
        val key = activeKey ?: return
        start { refreshCatalog(key) }
    }

    fun selectLandmark(id: Long?) {
        if (state.value.screen != AppScreen.Map) return
        mutableState.update { current ->
            if (id == null || current.landmarks.any { it.id == id }) current.copy(selectedId = id)
            else current
        }
    }

    fun openDraft() {
        if (!canActOn(AppScreen.Map)) return
        mutableState.update { it.copy(screen = AppScreen.Draft, message = it.draftMessage()) }
    }

    fun closeDraft() {
        if (!canActOn(AppScreen.Draft)) return
        mutableState.update { it.copy(screen = AppScreen.Map, message = null) }
    }

    fun openPinPicker() {
        if (!canActOn(AppScreen.Draft)) return
        mutableState.update { it.copy(screen = AppScreen.PickPin, message = null) }
    }

    fun closePinPicker() {
        if (!canActOn(AppScreen.PickPin)) return
        mutableState.update { it.copy(screen = AppScreen.Draft, message = it.draftMessage()) }
    }

    fun updateTitle(value: String) = updateDraft { it.copy(title = value) }

    fun updateLatitude(value: String) = updateDraft { it.copy(latitude = value) }

    fun updateLongitude(value: String) = updateDraft { it.copy(longitude = value) }

    fun confirmCoordinates(): Coordinates? {
        if (!canActOn(AppScreen.Draft)) return null
        val draft = state.value.draft
        val coordinates = parseCoordinates(draft.latitude, draft.longitude)
        if (coordinates == null) {
            showMessage(AppMessage.InvalidCoordinates)
        } else {
            updateDraft { it.copy(pin = coordinates) }
        }
        return coordinates
    }

    fun pickCoordinates(point: Coordinates) {
        if (!canActOn(AppScreen.PickPin) || !point.isValid) return
        mutableState.update { current ->
            current.copy(draft = current.draft.copy(
                latitude = point.latitude.toString(),
                longitude = point.longitude.toString(),
                pin = point,
            ))
        }
    }

    fun updatePhoto(photo: LandmarkPhoto?) {
        if (!canActOn(AppScreen.Draft)) return
        val rejection = photo?.rejection()
        if (rejection != null) photoFailed(rejection) else updateDraft { it.copy(photo = photo) }
    }

    fun photoFailed(reason: PhotoRejection) {
        if (!canActOn(AppScreen.Draft)) return
        showMessage(when (reason) {
            PhotoRejection.UNSUPPORTED -> AppMessage.PhotoUnsupported
            PhotoRejection.TOO_LARGE -> AppMessage.PhotoTooLarge
            PhotoRejection.UNREADABLE -> AppMessage.PhotoUnreadable
        })
    }

    fun submit() {
        val current = state.value
        if (!canActOn(AppScreen.Draft) || current.submissionUnknown) return
        val key = activeKey ?: return
        val title = current.draft.title.trim()
        if (title.isEmpty()) {
            showMessage(AppMessage.InvalidTitle)
            return
        }
        val coordinates = confirmCoordinates() ?: return
        start {
            val result = course.create(key, title, coordinates, current.draft.photo)
            currentCoroutineContext().ensureActive()
            when (result) {
                is CourseResult.Success -> {
                    mutableState.update {
                        it.copy(
                            screen = AppScreen.Map,
                            draft = LandmarkDraft(),
                            selectedId = null,
                            savedId = result.value,
                        )
                    }
                    refreshCatalog(key)
                }
                CourseResult.Forbidden -> invalidateCourseKey()
                CourseResult.Rejected -> showMessage(AppMessage.SubmissionRejected)
                else -> mutableState.update {
                    it.copy(submissionUnknown = true, message = AppMessage.SubmissionUnknown)
                }
            }
        }
    }

    fun checkMap() {
        if (!canActOn(AppScreen.Draft) || !state.value.submissionUnknown) return
        mutableState.update { it.copy(screen = AppScreen.Map, message = null) }
        refresh()
    }

    suspend fun loadPhoto(url: String): ByteArray? {
        if (profileId == null || activeKey == null) return null
        val session = state.value.sessionToken
        val photo = course.loadPhoto(url)
        currentCoroutineContext().ensureActive()
        return photo.takeIf { session == state.value.sessionToken }
    }

    private fun canActOn(screen: AppScreen): Boolean =
        state.value.screen == screen && !state.value.busy

    private fun updateDraft(transform: (LandmarkDraft) -> LandmarkDraft) {
        if (!canActOn(AppScreen.Draft)) return
        mutableState.update { it.copy(draft = transform(it.draft), message = it.draftMessage()) }
    }

    private fun AppState.draftMessage(): AppMessage? =
        AppMessage.SubmissionUnknown.takeIf { submissionUnknown }

    private fun showMessage(message: AppMessage) {
        mutableState.update { it.copy(message = message) }
    }

    private fun start(block: suspend () -> Unit) {
        val session = state.value.sessionToken
        mutableState.update { it.copy(busy = true, message = null) }
        operation = scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (state.value.sessionToken == session) showMessage(AppMessage.LocalStorageError)
            } finally {
                if (state.value.sessionToken == session) {
                    mutableState.update { it.copy(busy = false) }
                }
            }
        }
    }

    private suspend fun refreshCatalog(key: String) {
        mutableState.update { it.copy(catalog = CatalogStatus.Loading) }
        val result = course.list(key)
        currentCoroutineContext().ensureActive()
        when (result) {
            is CourseResult.Success -> applyCatalog(result.value, AppScreen.Map)
            CourseResult.Forbidden -> invalidateCourseKey()
            else -> mutableState.update {
                it.copy(catalog = CatalogStatus.Failed, message = AppMessage.CourseUnavailable)
            }
        }
    }

    private fun applyCatalog(catalog: CourseCatalog, screen: AppScreen) {
        val status = when {
            catalog.rowCount == 0 -> CatalogStatus.Empty
            catalog.landmarks.isEmpty() -> CatalogStatus.Unplottable
            else -> CatalogStatus.Ready
        }
        mutableState.update { current ->
            val arrivingSavedId = current.savedId?.takeIf { id ->
                current.landmarks.none { it.id == id } && catalog.landmarks.any { it.id == id }
            }
            val existingId = current.selectedId?.takeIf { id -> catalog.landmarks.any { it.id == id } }
            current.copy(
                screen = screen,
                landmarks = catalog.landmarks,
                catalog = status,
                selectedId = arrivingSavedId ?: existingId,
                submissionUnknown = current.submissionUnknown && screen != AppScreen.Map,
                message = null,
            )
        }
    }

    private fun invalidateCourseKey() {
        val previousScreen = state.value.screen
        if (previousScreen != AppScreen.Connect) reconnectScreen = previousScreen
        activeKey = null
        mutableState.update {
            it.copy(
                screen = AppScreen.Connect,
                landmarks = emptyList(),
                selectedId = null,
                catalog = CatalogStatus.Idle,
                message = AppMessage.CourseForbidden,
            )
        }
        profileId?.let(keys::remove)
    }
}
