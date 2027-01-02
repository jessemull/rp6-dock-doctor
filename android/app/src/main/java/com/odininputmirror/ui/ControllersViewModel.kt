package com.odininputmirror.ui

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.BondedGamepadReconnecter
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadBattery
import com.odininputmirror.data.PadNames
import com.odininputmirror.data.nameOf
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.isOwnVirtualDockPad
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.domain.profile.isCustomized
import com.odininputmirror.wakeSupervisor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class ControllerSlotRow(
    val index: Int,
    val stableId: String,
    val displayName: String,
    val connected: Boolean,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
    // Null for an empty slot.
    val rename: RenameTarget? = null,
)

/** A pad Android has paired that is turned off now, and so is not among the connected controllers. */
data class AwayPad(
    val stableId: String,
    val name: String,
)

data class ControllersUiState(
    val rows: List<ControllerSlotRow> = emptyList(),
    val connectedExternals: List<ControllerDevice> = emptyList(),
    // Paired pads that are off and in no slot, so they can still be picked.
    val awayPads: List<AwayPad> = emptyList(),
    // Stable id -> name with a short tag, for pads that share a name with another listed pad.
    val padLabels: Map<String, String> = emptyMap(),
    // By stable id, for the connected pads: with no level for one that reports none, and absent until asked.
    val batteries: Map<String, PadBattery> = emptyMap(),
    // The stable id of the pad whose button was just pressed, for a few seconds.
    val pressedId: String? = null,
    // The latest press placed on a pad, for the Pressed badge on its slot.
    val pressedButton: PressedButton? = null,
    val busy: Boolean = false,
    val error: String? = null,
    // The app restarted Bluetooth to bring a dropped pad back, and that did not finish.
    val bluetoothRestartFailed: Boolean = false,
)

/** The framework device a gamepad button press came from. */
data class PressedPad(
    val name: String,
    val controllerNumber: Int,
)

/** A press placed on the pad [stableId]; [seq] tells one press from the next. */
data class PressedButton(
    val stableId: String,
    val seq: Long,
)

class ControllersViewModel(
    private val appContext: Context,
    private val graph: InputMirrorGraph,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val write = Mutex()

    /** The user's names for controllers; a change shows here at once. */
    val padNames: PadNames = graph.padNames
    private val persistInFlight = AtomicInteger(0)
    private var pressedClear: Job? = null
    private var pressCount = 0L

    // Pads Android reported as unpaired. The paired list cannot say so for the last one: it reads as
    // unknown when empty.
    private val unpairedMacs: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val _state = MutableStateFlow(ControllersUiState())
    val state: StateFlow<ControllersUiState> = _state.asStateFlow()

    // Forgetting a pad in Android settings clears its slot at once, not on the next supervisor tick.
    private val bondChanges =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                noteBondChange(intent)
                viewModelScope.launch { refresh() }
            }
        }

    init {
        ContextCompat.registerReceiver(
            appContext,
            bondChanges,
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            // Sent by the Bluetooth app, which a not-exported receiver does not hear. Only the system
            // may send this action, and hearing it only rereads the pairing list.
            ContextCompat.RECEIVER_EXPORTED,
        )
        viewModelScope.launch {
            refresh()
            MirrorStateStore.snapshot.whileShown(_state).collect { refresh() }
        }
        viewModelScope.launch { graph.padNames.changes().collect { refresh() } }
        viewModelScope.launch {
            MirrorStateStore.batteries.collect { found -> _state.update { it.copy(batteries = found) } }
        }
        viewModelScope.launch {
            MirrorStateStore.bluetoothRestartFailed.collect { failed ->
                _state.update { it.copy(bluetoothRestartFailed = failed) }
            }
        }
    }

    private fun noteBondChange(intent: Intent) {
        val device =
            IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        val mac = device?.address?.let(BondedGamepadReconnecter::normalizeMac) ?: return
        val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
        val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
        when {
            state == BluetoothDevice.BOND_BONDED -> unpairedMacs.remove(mac)
            // A pairing that failed also ends in "none", without ever having been bonded.
            state == BluetoothDevice.BOND_NONE && previous == BluetoothDevice.BOND_BONDED -> unpairedMacs.add(mac)
        }
    }

    override fun onCleared() {
        // It throws only when the receiver is not registered, which leaves nothing to undo.
        runCatching { appContext.unregisterReceiver(bondChanges) }
    }

    fun assign(
        slotIndex: Int,
        device: ControllerDevice,
        onSaved: (() -> Unit)? = null,
    ) {
        val id = device.stableId ?: return
        assign(slotIndex, id, device.name, onSaved)
    }

    /** Put a paired pad that is off into a slot; it connects there when it is turned on. */
    fun assign(
        slotIndex: Int,
        pad: AwayPad,
    ) = assign(slotIndex, pad.stableId, pad.name)

    private fun assign(
        slotIndex: Int,
        id: String,
        name: String,
        onSaved: (() -> Unit)? = null,
    ) {
        persist(onSaved) {
            val settings = graph.settingsRepository.getSettings()
            val next =
                ControllerSlots.setSlotName(
                    settings.controllerSlotIds,
                    settings.controllerSlotNames,
                    slotIndex,
                    id,
                    name,
                ) ?: return@persist false
            graph.settingsRepository.setControllerSlotIds(next.first, next.second)
            true
        }
    }

    /** A tab that shows battery levels has opened. */
    fun batteriesShown() = graph.padBatteries.shown()

    /** Android's Bluetooth settings opened, so an earlier failure to open them no longer applies. */
    fun bluetoothSettingsOpened() {
        val failed = appContext.getString(R.string.controllers_could_not_open_bluetooth)
        _state.update { if (it.error == failed) it.copy(error = null) else it }
    }

    /** Android's Bluetooth settings did not open. */
    fun bluetoothSettingsFailed() {
        _state.update { it.copy(error = appContext.getString(R.string.controllers_could_not_open_bluetooth)) }
    }

    /** True when this pad already has a profile or remap the user made. */
    fun padHasUserMapping(stableId: String): Boolean {
        val device = _state.value.connectedExternals.firstOrNull { it.stableId == stableId } ?: return false
        val key = device.mappingKey ?: return false
        return isCustomized(graph.profileSource(key), graph.profileRepository.remaps(key))
    }

    /** Mark the pad behind [pressed]. Presses nobody can place are ignored. */
    fun identify(pressed: PressedPad) {
        val snapshot = MirrorStateStore.snapshot.value ?: return
        val id =
            identifyPressedPad(
                pressed = pressed,
                devices = snapshot.devices,
                slots = _state.value.rows.map { it.stableId },
                forwardedSource = snapshot.status.source.takeIf { snapshot.status.running },
            ) ?: return
        val press = PressedButton(id, ++pressCount)
        _state.update { it.copy(pressedId = id, pressedButton = press) }
        pressedClear?.cancel()
        pressedClear =
            viewModelScope.launch {
                delay(PRESSED_HIGHLIGHT_MS)
                // Cleared whole, so a card that comes back into view does not show an old press.
                _state.update { if (it.pressedButton == press) it.copy(pressedId = null, pressedButton = null) else it }
            }
    }

    fun clear(slotIndex: Int) =
        persist {
            val settings = graph.settingsRepository.getSettings()
            val next =
                ControllerSlots.setSlotName(
                    settings.controllerSlotIds,
                    settings.controllerSlotNames,
                    slotIndex,
                    null,
                    null,
                ) ?: return@persist false
            graph.settingsRepository.setControllerSlotIds(next.first, next.second)
            true
        }

    fun move(
        slotIndex: Int,
        delta: Int,
    ) = persist {
        val settings = graph.settingsRepository.getSettings()
        val nextIds =
            ControllerSlots.move(settings.controllerSlotIds, slotIndex, delta)
                ?: return@persist false
        val names = ControllerSlots.normalize(settings.controllerSlotNames).toMutableList()
        val target = slotIndex + delta
        val tmp = names[slotIndex]
        names[slotIndex] = names[target]
        names[target] = tmp
        graph.settingsRepository.setControllerSlotIds(nextIds, names)
        true
    }

    private fun persist(
        onSaved: (() -> Unit)? = null,
        action: () -> Boolean,
    ) {
        persistInFlight.incrementAndGet()
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            var saved = false
            try {
                withContext(io) {
                    write.withLock { saved = action() }
                    wakeSupervisor()
                }
                refresh()
                if (saved) onSaved?.invoke()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w(TAG, "Could not save controller slots", error)
                _state.update {
                    it.copy(
                        error = appContext.getString(R.string.controllers_could_not_save_try_again),
                    )
                }
            } finally {
                if (persistInFlight.decrementAndGet() == 0) {
                    _state.update { it.copy(busy = false) }
                }
            }
        }
    }

    private suspend fun refresh() {
        var clearedForgotten = false
        val apply =
            withContext(io) {
                write.withLock {
                    val settings = graph.settingsRepository.getSettings()
                    var listingError: String? = null
                    val snapshotDevices = MirrorStateStore.snapshot.value?.devices
                    val devices =
                        if (!snapshotDevices.isNullOrEmpty()) {
                            snapshotDevices
                        } else {
                            runCatching { graph.getConnectedDevices() }
                                .onFailure { AppLog.w(TAG, "Could not list controllers", it) }
                                .getOrElse {
                                    listingError =
                                        appContext.getString(R.string.controllers_could_not_list_controllers_reopen)
                                    emptyList()
                                }
                        }
                    val bonded = graph.bondedGamepadReconnecter.bondedMacs()
                    if (bonded != null) graph.seenPads.retainOnly(bonded)
                    var slots = ControllerSlots.normalize(settings.controllerSlotIds)
                    var names = ControllerSlots.normalize(settings.controllerSlotNames)
                    // One view of it for the whole pass: Android can report another meanwhile.
                    val unpaired = unpairedMacs.toSet()
                    forgetNamesOfUnpaired(slots, devices, bonded, unpaired)
                    val forgotten = forgottenSlots(slots, devices, bonded, graph.seenPads.everBonded(), unpaired)
                    // Saved by something else since they were read, such as a restored backup: looked at next time.
                    val slotsChanged = forgotten.isNotEmpty() && savedSlots() != slots
                    if (forgotten.isNotEmpty() && !slotsChanged) {
                        slots = slots.mapIndexed { index, id -> if (index in forgotten) "" else id }
                        names = names.mapIndexed { index, name -> if (index in forgotten) "" else name }
                        graph.settingsRepository.setControllerSlotIds(slots, names)
                        AppLog.i(TAG, "Cleared ${forgotten.size} slot(s) whose pad is no longer paired")
                        clearedForgotten = true
                    }
                    if (!slotsChanged) forgetPairings(devices, bonded, unpaired)
                    val labeled =
                        controllerSlotRows(
                            slots = slots,
                            names = names,
                            devices = devices,
                            favoriteExternalName = settings.favoriteExternalName,
                            bondedMacs = bonded,
                            seenPads = graph.seenPads.all(),
                            ownNames = graph.padNames.all(),
                        )
                    if (labeled.namesToBackfill != null && savedSlots() == slots) {
                        graph.settingsRepository.setControllerSlotIds(slots, labeled.namesToBackfill)
                    }
                    // Only what was read here: presses and saves keep changing the rest meanwhile.
                    val listFailed = listingError
                    // Without the built-in pad one of these may be the handheld's own, and no player
                    // can be forwarded, so none is offered.
                    val builtInListed = devices.any { it.isInternal }
                    val merge: (ControllersUiState) -> ControllersUiState = { current ->
                        current.copy(
                            rows = labeled.rows,
                            connectedExternals = if (builtInListed) labeled.externals else emptyList(),
                            awayPads = if (builtInListed) labeled.awayPads else emptyList(),
                            padLabels = labeled.padLabels,
                            error =
                                listFailed ?: current.error.takeUnless {
                                    it == appContext.getString(R.string.controllers_could_not_list_controllers_reopen)
                                },
                        )
                    }
                    merge
                }
            }
        _state.update(apply)
        if (clearedForgotten) withContext(io) { wakeSupervisor() }
    }

    private fun savedSlots() = ControllerSlots.normalize(graph.settingsRepository.getSettings().controllerSlotIds)

    /** Notes which pads in a slot or with a name are paired, and drops the names of those no longer so. */
    private fun forgetNamesOfUnpaired(
        slots: List<String>,
        devices: List<ControllerDevice>,
        bonded: Set<String>?,
        unpaired: Set<String>,
    ) {
        val named =
            graph.padNames
                .all()
                .keys
                .toList()
        if (bonded != null) {
            graph.seenPads.noteBonded((slots + named).mapNotNull(::bluetoothMacOf).filter { it in bonded }.toSet())
        }
        val gone = forgottenSlots(named, devices, bonded, graph.seenPads.everBonded(), unpaired)
        graph.padNames.forget(gone.map { named[it] })
    }

    /**
     * Drops what was known of the pairing of a pad that is unpaired and gone, once its slot and name are
     * cleared: used by cable later, it must keep the slot and name it is given then.
     */
    private fun forgetPairings(
        devices: List<ControllerDevice>,
        bonded: Set<String>?,
        unpaired: Set<String>,
    ) {
        val connected = devices.mapNotNull { pad -> pad.stableId?.let(::bluetoothMacOf) }.toSet()
        val gone =
            (graph.seenPads.everBonded() + unpaired).filter { mac ->
                mac !in connected && (mac in unpaired || (bonded != null && mac !in bonded))
            }
        graph.seenPads.forgetBonded(gone.toSet())
        unpairedMacs.removeAll(gone.toSet())
    }

    private fun wakeSupervisor() = appContext.wakeSupervisor(TAG)

    companion object {
        private const val TAG = "ControllersVM"
        private const val PRESSED_HIGHLIGHT_MS = 3_000L

        val factory: ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY])
                    ControllersViewModel(app, app.appGraph)
                }
            }
    }
}

internal data class ControllerSlotLabels(
    val rows: List<ControllerSlotRow>,
    val externals: List<ControllerDevice>,
    val namesToBackfill: List<String>?,
    val padLabels: Map<String, String> = emptyMap(),
    val awayPads: List<AwayPad> = emptyList(),
)

/**
 * Names with a short tag for pads that share a name, keyed by stable id: the end of the Bluetooth
 * address (`Pad (B2:C3)`) or of a USB serial, else `Pad (#n)`. When the short ends match, more of
 * the address is shown (`Pad (11:00:01)`). [pads] is stable id to name, in list order. A pad whose
 * name is unique gets no entry.
 */
internal fun distinctPadLabels(pads: List<Pair<String, String>>): Map<String, String> {
    val labels = mutableMapOf<String, String>()
    pads
        .distinctBy { it.first }
        .filter { (id, name) -> id.isNotBlank() && name.isNotBlank() }
        .groupBy { (_, name) -> name.lowercase() }
        .values
        .filter { it.size > 1 }
        .forEach { group ->
            val options = group.map { (id, _) -> padTags(id) }
            val tags =
                (0 until (options.maxOfOrNull { it.size } ?: 0))
                    .map { level -> options.map { it.getOrNull(level) ?: it.lastOrNull() } }
                    .firstOrNull { level -> level.none { it == null } && level.toSet().size == level.size }
            group.forEachIndexed { index, (id, name) ->
                val tag = tags?.get(index) ?: "#${index + 1}"
                labels[id] = "$name ($tag)"
            }
        }
    return labels
}

private val NAME_ORDINAL = Regex("/name/.+/(\\d+)$")

/** A pad's tags, shortest first; the next one is used only when the shorter ones collide. */
private fun padTags(stableId: String): List<String> {
    BondedGamepadReconnecter.macFromStableId(stableId)?.let { mac ->
        return listOf(mac.takeLast(5), mac.takeLast(8), mac)
    }
    if (stableId.startsWith("uniq/")) {
        val serial = stableId.removePrefix("uniq/").uppercase()
        return listOf(serial.takeLast(4), serial.takeLast(8), serial).distinct()
    }
    NAME_ORDINAL.find(stableId)?.let { return listOf("#${it.groupValues[1]}") }
    if ("/name/" in stableId) return listOf("#1")
    return emptyList()
}

private val DOCK_PAD_NUMBER = Regex("^Dock Pad ([2-4])$", RegexOption.IGNORE_CASE)

/**
 * The stable id of the physical pad behind a button press, or null when no pad can be named.
 *
 * A pad that is not being forwarded presses as itself. Forwarded pads are hidden from Android, so
 * their presses arrive elsewhere: Controller 1 replays onto the built-in controller, and Controllers
 * 2–4 press as Dock Pad 2–4. A built-in press therefore names the forwarded pad only while
 * [forwardedSource] is set; the built-in buttons themselves cannot be told apart from it.
 */
internal fun identifyPressedPad(
    pressed: PressedPad,
    devices: List<ControllerDevice>,
    slots: List<String>,
    forwardedSource: String?,
): String? {
    DOCK_PAD_NUMBER.find(pressed.name.trim())?.let { match ->
        return slots.getOrNull(match.groupValues[1].toInt() - 1)?.takeIf { it.isNotBlank() }
    }
    if (pressed.controllerNumber <= 0) return null
    val sameNumber = devices.filter { it.controllerNumber == pressed.controllerNumber }
    val device = sameNumber.firstOrNull { it.name == pressed.name } ?: sameNumber.singleOrNull() ?: return null
    if (device.isInternal) {
        val source = forwardedSource ?: return null
        return devices.firstOrNull { !it.isInternal && it.path == source }?.stableId
    }
    if (device.isOwnVirtualDockPad()) return null
    return device.stableId?.takeIf { it.isNotBlank() }
}

/**
 * The Bluetooth MAC a stable id names, or null. Only the colon form the kernel reports for a
 * Bluetooth pad counts: a USB serial can also be twelve hex digits, and has no pairing to check.
 */
internal fun bluetoothMacOf(stableId: String): String? {
    val uniq = stableId.substringAfterLast("uniq/", missingDelimiterValue = "")
    if (':' !in uniq) return null
    return BondedGamepadReconnecter.macFromStableId(uniq)
}

private fun externalsOf(devices: List<ControllerDevice>) =
    devices.filter {
        !it.isInternal && !it.stableId.isNullOrBlank() && !it.isOwnVirtualDockPad()
    }

/**
 * Slots that remember a Bluetooth pad Android no longer has paired: the user forgot it. Never a
 * pad that is connected, nor an address in neither [everBonded] nor [unpaired]: a USB pad can report
 * its Bluetooth address without ever having been paired. When [bondedMacs] is null (the list is empty
 * or could not be read), only the pads Android reported as unpaired, in [unpaired], count.
 */
internal fun forgottenSlots(
    slots: List<String>,
    devices: List<ControllerDevice>,
    bondedMacs: Set<String>?,
    everBonded: Set<String>,
    unpaired: Set<String> = emptySet(),
): Set<Int> {
    val externals = externalsOf(devices)
    return slots.indices
        .filter { index ->
            val id = slots[index]
            val mac = bluetoothMacOf(id) ?: return@filter false
            val gone = mac in unpaired || (bondedMacs != null && mac in everBonded && mac !in bondedMacs)
            gone && externals.none { it.isFavorite(id) }
        }.toSet()
}

/**
 * [bondedMacs] decides which absent pads still count toward a shared name: a Bluetooth pad that is
 * off but still paired does, so its tag stays until it is forgotten. A pad with no Bluetooth MAC
 * (USB, 2.4 GHz dongle) counts only while connected. Null keeps every absent Bluetooth pad.
 *
 * [seenPads] (address to name) are pads seen connected before. Those still paired, off now and in
 * no slot come back as `awayPads`, so they can be picked while off. Nothing can be said about them
 * when [bondedMacs] is null: the pairing cannot be checked.
 *
 * [ownNames] are the names the user gave pads. They are only shown: the saved names stay the reported ones.
 */
internal fun controllerSlotRows(
    slots: List<String>,
    names: List<String>,
    devices: List<ControllerDevice>,
    favoriteExternalName: String?,
    bondedMacs: Set<String>? = null,
    seenPads: Map<String, String> = emptyMap(),
    ownNames: Map<String, String> = emptyMap(),
): ControllerSlotLabels {
    val externals = externalsOf(devices)
    var namesToBackfill: List<String>? = null
    val away = awayPadsOf(externals, slots, bondedMacs, seenPads)
    val padLabels =
        padLabels(
            externals.map { it.stableId!! to it.name } +
                away.map { it.stableId to it.name } +
                absentSlotNames(slots, names, externals, bondedMacs),
            ownNames,
        )
    val rows =
        slots.mapIndexed { index, id ->
            val device = externals.firstOrNull { it.isFavorite(id) }
            val cached = names[index]
            if (device != null && device.name.isNotBlank() && cached != device.name) {
                val next = (namesToBackfill ?: names).toMutableList()
                next[index] = device.name
                namesToBackfill = next
            }
            val label = namesToBackfill?.getOrNull(index) ?: cached
            val reported =
                when {
                    device != null -> device.name
                    id.isBlank() -> ""
                    label.isNotBlank() -> label
                    index == 0 && !favoriteExternalName.isNullOrBlank() -> favoriteExternalName
                    else -> id
                }
            // A pad that is off and not paired has no label, but keeps the name it was given.
            val name = padLabels[device?.stableId ?: id] ?: ownNames.nameOf(id) ?: reported
            ControllerSlotRow(
                index = index,
                stableId = id,
                displayName = name,
                connected = id.isBlank() || device != null,
                canMoveUp = index > 0,
                canMoveDown = index < ControllerSlots.COUNT - 1,
                rename = renameTarget(id, reported, ownNames),
            )
        }
    return ControllerSlotLabels(rows, externals, namesToBackfill, padLabels, away)
}

/** Pads seen before that are still paired, off now and in no slot. */
private fun awayPadsOf(
    externals: List<ControllerDevice>,
    slots: List<String>,
    bondedMacs: Set<String>?,
    seenPads: Map<String, String>,
): List<AwayPad> =
    if (bondedMacs == null) {
        emptyList()
    } else {
        seenPads
            .filter { (mac, _) -> mac in bondedMacs }
            .map { (mac, name) -> AwayPad("uniq/${mac.lowercase()}", name) }
            .filter { pad ->
                externals.none { it.isFavorite(pad.stableId) } && slots.none { sameStableId(it, pad.stableId) }
            }.sortedWith(compareBy({ it.name.lowercase() }, { it.stableId }))
    }

/** The saved names of slots whose pad is off but still counts toward a shared name. */
private fun absentSlotNames(
    slots: List<String>,
    names: List<String>,
    externals: List<ControllerDevice>,
    bondedMacs: Set<String>?,
): List<Pair<String, String>> =
    slots.mapIndexedNotNull { index, id ->
        if (id.isBlank() || externals.any { it.isFavorite(id) }) return@mapIndexedNotNull null
        val mac = bluetoothMacOf(id) ?: return@mapIndexedNotNull null
        if (bondedMacs != null && mac !in bondedMacs) return@mapIndexedNotNull null
        id to names.getOrElse(index) { "" }
    }
