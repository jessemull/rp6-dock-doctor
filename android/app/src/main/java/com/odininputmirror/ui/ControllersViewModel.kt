package com.odininputmirror.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.odininputmirror.BuildConfig
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.isOwnVirtualDockPad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ControllerSlotRow(
    val index: Int,
    val playerLabel: String,
    val stableId: String,
    val displayName: String,
    val connected: Boolean,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
)

data class ControllersUiState(
    val rows: List<ControllerSlotRow> = emptyList(),
    val connectedExternals: List<ControllerDevice> = emptyList(),
    val pickingSlot: Int? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

class ControllersViewModel(
    private val appContext: Context,
    private val graph: InputMirrorGraph,
) : ViewModel() {
    private val write = Mutex()
    private val _state = MutableStateFlow(ControllersUiState())
    val state: StateFlow<ControllersUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            refresh()
            MirrorStateStore.snapshot.collect { refresh() }
        }
    }

    fun openPicker(slotIndex: Int) {
        _state.update { it.copy(pickingSlot = slotIndex, error = null) }
    }

    fun dismissPicker() {
        _state.update { it.copy(pickingSlot = null) }
    }

    fun assign(slotIndex: Int, device: ControllerDevice) {
        val id = device.stableId ?: return
        persist {
            val settings = graph.settingsRepository.getSettings()
            val next = ControllerSlots.setSlotName(
                settings.controllerSlotIds,
                settings.controllerSlotNames,
                slotIndex,
                id,
                device.name,
            ) ?: return@persist
            graph.settingsRepository.setControllerSlotIds(next.first, next.second)
        }
        _state.update { it.copy(pickingSlot = null) }
    }

    fun clear(slotIndex: Int) = persist {
        val settings = graph.settingsRepository.getSettings()
        val next = ControllerSlots.setSlotName(
            settings.controllerSlotIds,
            settings.controllerSlotNames,
            slotIndex,
            null,
            null,
        ) ?: return@persist
        graph.settingsRepository.setControllerSlotIds(next.first, next.second)
    }

    fun move(slotIndex: Int, delta: Int) = persist {
        val settings = graph.settingsRepository.getSettings()
        val nextIds = ControllerSlots.move(settings.controllerSlotIds, slotIndex, delta)
            ?: return@persist
        val names = ControllerSlots.normalize(settings.controllerSlotNames).toMutableList()
        val target = slotIndex + delta
        val tmp = names[slotIndex]
        names[slotIndex] = names[target]
        names[target] = tmp
        graph.settingsRepository.setControllerSlotIds(nextIds, names)
    }

    private fun persist(action: () -> Unit) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                withContext(Dispatchers.IO) {
                    write.withLock { action() }
                }
                wakeSupervisor()
                refresh()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w(TAG, "Could not save controller slots", error)
                _state.update {
                    it.copy(
                        busy = false,
                        error = "Could not save. ${error.message ?: error}",
                    )
                }
            }
        }
    }

    private suspend fun refresh() {
        val snapshot = withContext(Dispatchers.IO) {
            val settings = graph.settingsRepository.getSettings()
            val devices = MirrorStateStore.snapshot.value?.devices
                ?: runCatching { graph.getConnectedDevices() }.getOrDefault(emptyList())
            val slots = ControllerSlots.normalize(settings.controllerSlotIds)
            val names = ControllerSlots.normalize(settings.controllerSlotNames)
            val externals = devices.filter {
                !it.isInternal && !it.stableId.isNullOrBlank() && !it.isOwnVirtualDockPad()
            }
            var namesToBackfill: List<String>? = null
            val rows = slots.mapIndexed { index, id ->
                val device = externals.firstOrNull { it.isFavorite(id) }
                val cached = names[index]
                if (device != null && device.name.isNotBlank() && cached != device.name) {
                    val next = (namesToBackfill ?: names).toMutableList()
                    next[index] = device.name
                    namesToBackfill = next
                }
                val label = namesToBackfill?.getOrNull(index) ?: cached
                val name = when {
                    device != null -> device.name
                    id.isBlank() -> "Empty"
                    label.isNotBlank() -> label
                    index == 0 && !settings.favoriteExternalName.isNullOrBlank() ->
                        settings.favoriteExternalName!!
                    else -> id
                }
                ControllerSlotRow(
                    index = index,
                    playerLabel = "Controller ${index + 1}",
                    stableId = id,
                    displayName = name,
                    connected = id.isBlank() || device != null,
                    canMoveUp = index > 0,
                    canMoveDown = index < ControllerSlots.COUNT - 1,
                )
            }
            ControllersUiState(
                rows = rows,
                connectedExternals = externals,
                pickingSlot = _state.value.pickingSlot,
                busy = false,
                error = _state.value.error,
            ) to namesToBackfill?.let { slots to it }
        }
        _state.value = snapshot.first
        // Persist names off the snapshot collector path — never wake the supervisor for a label.
        val backfill = snapshot.second
        if (backfill != null) {
            withContext(Dispatchers.IO) {
                write.withLock {
                    graph.settingsRepository.setControllerSlotIds(backfill.first, backfill.second)
                }
            }
        }
    }

    private fun wakeSupervisor() {
        val intent = android.content.Intent(appContext, InputMirrorSupervisorService::class.java)
        appContext.startForegroundService(intent)
        MirrorStateStore.wake()
    }

    companion object {
        private const val TAG = "ControllersVM"

        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = context.applicationContext
                val graph = InputMirrorGraph.of(app, forceDockMode = BuildConfig.FORCE_DOCK_MODE_FOR_DEV)
                return ControllersViewModel(app, graph) as T
            }
        }
    }
}
