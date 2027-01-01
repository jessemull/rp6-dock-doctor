package com.odininputmirror.ui.profile

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.remapChoices
import com.odininputmirror.domain.profile.remapRows
import com.odininputmirror.domain.profile.stickDirections
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.repository.ProfileRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RemapUiState(
    val open: Boolean = false,
    val controllerName: String = "",
    val rows: List<GamepadRole> = emptyList(),
    val choices: List<RoleTarget> = emptyList(),
    val remaps: Remaps = Remaps(),
    /** The control, or one direction of a stick, whose choice list is open. */
    val picking: RoleTarget? = null,
    val blocker: MappingBlocker? = null,
)

/**
 * The user's preferences between roles ("A does: B"). Chosen from lists, never captured: a remap
 * names roles, not codes, so it holds whatever profile the pad has now or gets later.
 */
class RemapController(
    private val profiles: ProfileRepository,
    private val devices: InputDeviceRepository,
    private val settings: MirrorSettingsRepository,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** A change was written, here or by a reset, and the config generation that carries it raised. */
    val onSaved: () -> Unit = {},
    /** A change could not be written: a newer version of the app wrote this pad's record. */
    private val onSaveRefused: () -> Unit = {},
) {
    private val _state = MutableStateFlow(RemapUiState())
    val state: StateFlow<RemapUiState> = _state.asStateFlow()
    private var key: MappingKey? = null
    private var openedWith = Remaps()

    // Whether [key]'s remaps have been read. Until then the state's empty remaps must not be written.
    private var loaded = false
    private var loader: Job? = null

    // The latest write. Each waits for the one before, so an older change never lands last.
    private var saving: Job? = null

    fun open(
        controllerName: String,
        key: MappingKey,
        player: Int = 1,
    ) {
        if (_state.value.open) return
        this.key = key
        loaded = false
        loader?.cancel()
        loader =
            scope.launch {
                val (traits, remaps) =
                    withContext(ioDispatcher) {
                        (if (player > 1) devices.dockPadTraits() else devices.targetTraits()) to profiles.remaps(key)
                    }
                if (traits == null) {
                    AppLog.w(TAG, "Remap could not start for player $player: target traits unreadable")
                    _state.value =
                        RemapUiState(
                            open = true,
                            controllerName = controllerName,
                            blocker = MappingBlocker.BuiltInUnreadable,
                        )
                    return@launch
                }
                val slots = mappingSlots(traits)
                openedWith = remaps
                loaded = true
                _state.value =
                    RemapUiState(
                        open = true,
                        controllerName = controllerName,
                        rows = remapRows(slots),
                        choices = remapChoices(slots),
                        remaps = remaps,
                    )
            }
    }

    /** Read the remaps again, after something other than this screen wrote them. */
    fun reload() {
        val profileKey = key ?: return
        scope.launch {
            val remaps = withContext(ioDispatcher) { profiles.remaps(profileKey) }
            // Another controller may have been opened meanwhile.
            if (key != profileKey) return@launch
            openedWith = remaps
            _state.update { it.copy(remaps = remaps) }
        }
    }

    fun startPicking(role: GamepadRole) = startPicking(RoleTarget(role))

    fun startPicking(from: RoleTarget) = _state.update { it.copy(picking = from) }

    fun cancelPicking() = _state.update { it.copy(picking = null) }

    fun pick(target: RoleTarget) {
        _state.update { state ->
            val from = state.picking ?: return@update state
            state.copy(remaps = state.remaps.with(from, target), picking = null)
        }
        persist()
    }

    /** Make [role] act as itself again; for a stick's press, every direction of that stick too. */
    fun clear(role: GamepadRole) {
        _state.update { state ->
            val cleared =
                stickDirections(role).fold(state.remaps.with(role, RoleTarget(role))) { remaps, way ->
                    remaps.with(way, way)
                }
            state.copy(remaps = cleared, picking = null)
        }
        persist()
    }

    fun applyPreset(preset: Remaps) {
        _state.update { it.copy(remaps = preset, picking = null) }
        persist()
    }

    fun reset() {
        _state.update { it.copy(remaps = Remaps(), picking = null) }
        persist()
    }

    /** Leave. Every change was already written as it was made. */
    fun close() {
        persist()
        loader?.cancel()
        loader = null
        key = null
        loaded = false
        _state.value = RemapUiState()
    }

    /**
     * Write the remaps as soon as they change, so the mirror applies them while the setup screen is
     * still open and the live view shows the result straight away.
     */
    private fun persist() {
        val profileKey = key?.takeIf { loaded } ?: return
        val remaps = _state.value.remaps
        if (remaps == openedWith) return
        openedWith = remaps
        val previous = saving
        saving =
            scope.launch(ioDispatcher) {
                withContext(NonCancellable) {
                    previous?.join()
                    if (profiles.saveRemaps(profileKey, remaps)) {
                        settings.bumpConfigGeneration()
                        onSaved()
                    } else {
                        // Show what is stored, not the change that was not kept.
                        val stored = profiles.remaps(profileKey)
                        openedWith = stored
                        _state.update { if (it.open && key == profileKey) it.copy(remaps = stored) else it }
                        onSaveRefused()
                    }
                }
            }
    }

    private companion object {
        const val TAG = "RemapController"
    }
}
