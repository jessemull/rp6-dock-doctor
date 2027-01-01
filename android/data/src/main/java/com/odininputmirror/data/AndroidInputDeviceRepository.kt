package com.odininputmirror.data

import android.os.SystemClock
import android.view.InputDevice
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.FrameworkDevice
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.domain.profile.ControllerIdentity
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.repository.InputDeviceRepository
import java.io.File
import java.util.Locale

internal class AndroidInputDeviceRepository(
    private val shell: MirrorShell = UnavailableShell,
    private val pathExists: (String) -> Boolean = { File(it).exists() },
    private val manualInternalGuidProvider: () -> String? = { null },
    private val manualInternalIdProvider: () -> String? = { null },
    // Path of the mirror source we may have hidden (its /dev node unlinked). Lets us re-materialise
    // it from /proc so the UI and auto-mirror logic still see the controller being mirrored.
    private val hiddenSourcePathProvider: () -> String? = { null },
    // The Controllers 2–4 sources the running mirror was started with, hidden the same way.
    private val hiddenExtraSourcesProvider: () -> List<String> = { emptyList() },
    // True only while the mirror is actually running. Gates re-materialisation so a STALE persisted
    // source (from a prior session, e.g. a real node that never has a /dev entry) is never revived
    // when nothing is running — which would otherwise block restarting on the live node.
    private val mirrorRunningProvider: () -> Boolean = { false },
    private val keyLayouts: KeyLayoutFiles = KeyLayoutFiles(),
    // The nodes the app asked the mirror to hide. Out of /dev because of us, so the handheld
    // detection still counts them as present (see HandheldSnapshot).
    private val hiddenNodesProvider: () -> Set<String> = { emptySet() },
    // A firmware vendor inferred on an earlier read, remembered so an unlisted handheld is still
    // recognised with no external pad connected. Written back whenever a read changes it.
    private val learnedVendorProvider: () -> Int? = { null },
    private val onLearnedVendorChanged: (Int?) -> Unit = {},
    private val rearKeys: Boolean = false,
) : InputDeviceRepository {
    private fun handheldSnapshot(entries: List<ProcInputEntry>): HandheldSnapshot =
        HandheldSnapshot(entries, pathExists, hiddenNodesProvider(), learnedVendorProvider())

    // Per thread, so one caller's held read never answers another's later question.
    private val held = ThreadLocal<DeviceLists>()

    private val known =
        KeptDeviceLists(
            readKernel = ::fetchProcEntries,
            toAndroid = ::frameworkDevicesAmong,
            stateNow = { InputDevice.getDeviceIds().toSet() to mirrorRunningProvider() },
            nowMs = SystemClock::elapsedRealtime,
        )

    override fun <T> inOneRead(block: () -> T): T =
        holding({ DeviceLists(::fetchProcEntries, ::frameworkDevicesAmong) }, block)

    override fun <T> inKnownRead(block: () -> T): T = holding(known::current, block)

    private fun <T> holding(
        lists: () -> DeviceLists,
        block: () -> T,
    ): T {
        if (held.get() != null) return block()
        held.set(lists())
        return try {
            block()
        } finally {
            held.remove()
        }
    }

    private val builtIn = BuiltInPad(keyLayouts, rearKeys)

    /**
     * What the internal pad can actually receive, straight from the running system: its capability
     * bitmasks out of /proc, and its Android key layout for what the codes mean.
     */
    override fun dockPadTraits(): TargetTraits = DOCK_PAD_TRAITS.copy(rearKeys = rearKeys)

    override fun targetTraits(): TargetTraits? {
        if (builtIn.traits == null) inKnownRead(::getConnectedControllers)
        return builtIn.traits
    }

    // The real pad keeps its /proc entry — bitmasks included — even while its /dev node is hidden,
    // which is exactly when seeding runs.
    override fun sourceTraits(key: MappingKey): TargetTraits? {
        val entries = readProcEntries()
        val entry = realEntryFor(key, entries) ?: return null
        if (entry.keyBits.isEmpty() && entry.absBits.isEmpty()) {
            return null
        }
        return TargetTraits(keys = entry.keyBits, axes = entry.absBits)
    }

    override fun twinPassesCodesThrough(): Boolean = handheldSnapshot(readProcEntries()).twinPassesCodesThrough

    // The real pad's own /proc entry, which keeps its bus, version and name while its node is hidden.
    override fun identity(key: MappingKey): ControllerIdentity? {
        val entries = readProcEntries()
        val entry = realEntryFor(key, entries) ?: return null
        return ControllerIdentity(
            entry.bus,
            entry.vendorId,
            entry.productId,
            entry.version,
            entry.name,
            entry.uniq,
            entry.path,
        )
    }

    /** The real pad this key names. Two pads of one model must not collapse onto the first node. */
    internal fun realEntryFor(
        key: MappingKey,
        entries: List<ProcInputEntry>,
    ): ProcInputEntry? {
        val firmwareVendors = handheldSnapshot(entries).firmwareVendors
        val reals =
            entries.filter {
                it.vendorId !in firmwareVendors &&
                    it.vendorId != 0 &&
                    MappingKey.of(it.vendorId, it.productId) == key.model()
            }
        val pad = key.value.substringAfter('/', missingDelimiterValue = "")
        if (pad.isBlank()) return reals.firstOrNull()
        return reals.firstOrNull { sameStableId(resolveStableId(it, entries), pad) }
            ?: numberedEntry(pad, reals)
    }

    // The second and later pads sharing one id are named `<model>/name/<name>/<n>` (see
    // [disambiguateStableIds]): the pad carrying the serial, else the oldest, keeps the id, and the
    // rest count from 2 in input order.
    private fun numberedEntry(
        pad: String,
        reals: List<ProcInputEntry>,
    ): ProcInputEntry? {
        val match = NUMBERED_PAD.find(pad) ?: return null
        val (name, ordinal) = match.destructured
        val named = reals.filter { it.name.equals(name, ignoreCase = true) }.sortedBy { it.inputNumber }
        val keeper = named.firstOrNull { it.uniq.isNotBlank() } ?: named.firstOrNull()
        return named.filter { it !== keeper }.getOrNull(ordinal.toInt() - 2)
    }

    override fun frameworkDevice(path: String): FrameworkDevice? = frameworkDevices().firstOrNull { it.path == path }

    override fun frameworkDevices(): List<FrameworkDevice> =
        held.get()?.android ?: frameworkDevicesAmong(fetchProcEntries())

    // A node the mirror hid stays in the kernel's list, but Android no longer has it.
    private fun frameworkDevicesAmong(entries: List<ProcInputEntry>): List<FrameworkDevice> =
        androidDeviceList(entries.filter { pathExists(it.path) }, androidInputs(), keyLayouts::fileFor)

    // What the daemon actually reads: the twin when the firmware republished the pad, else the pad.
    override fun readNodeLayout(path: String): Layout? {
        // Not cached: a twin keeps its ids and name when its pad changes mode, and only the bits differ.
        val entry = readProcEntries().firstOrNull { it.path == path } ?: return null
        if (entry.keyBits.isEmpty() && entry.absBits.isEmpty()) return null
        return Layout(keys = entry.keyBits, axes = entry.absBits)
    }

    override fun controllersChanged() {
        known.drop()
        builtIn.forget()
    }

    /** Every node's own unique string, empty for a node that has none (a firmware twin). */
    fun nodeUniqs(): Map<String, String> = readProcEntries().associate { it.path to it.uniq }

    /** The kernel's list as the surrounding [inOneRead] read it, or empty outside one. */
    fun kernelText(): String =
        held
            .get()
            ?.also { it.kernel }
            ?.kernelText
            .orEmpty()

    private fun readProcEntries(): List<ProcInputEntry> = held.get()?.kernel ?: fetchProcEntries()

    private fun fetchProcEntries(): List<ProcInputEntry> {
        // Prefer PServer (same view the daemon uses). The staged read can come back empty, so fall
        // back to a direct app read; /proc/bus/input/devices is world-readable on RP6.
        val viaShell = shell.read("cat /proc/bus/input/devices")
        val raw =
            viaShell.ifBlank {
                runCatching { File("/proc/bus/input/devices").readText() }
                    .onFailure { AppLog.w("InputDevices", "Could not read the input device list", it) }
                    .getOrDefault("")
            }
        held.get()?.kernelText = raw
        return raw.split(BLANK_LINE).mapNotNull { parseProcInputBlock(it) }
    }

    // Both lists come from the one read, so a caller outside [inOneRead] still pays for one.
    override fun getConnectedControllers(): List<ControllerDevice> =
        inOneRead {
            val procEntries = readProcEntries()
            rememberLearnedVendor(procEntries)

            val mirroredNames = computeMirroredNames(procEntries)

            // One controller can be several nodes under one descriptor, such as a PlayStation pad's touchpad
            // and motion sensors. The last one wins, so the one with the buttons goes last.
            val withButtons = procEntries.filter { it.hasPadButtons }.map { it.path }.toSet()
            val hub = frameworkDevices().sortedBy { it.path in withButtons }.associateBy { it.descriptor }
            val candidates =
                InputDevice
                    .getDeviceIds()
                    .asSequence()
                    .mapNotNull { id -> InputDevice.getDevice(id) }
                    .filter { device -> isPhysicalGameController(device) }
                    .map { it.toCandidate(hub[it.descriptor]) }
                    .toList()
            val framework = resolveControllerDevices(candidates, procEntries, mirroredNames)

            val devices =
                disambiguateStableIds(
                    framework + hiddenSourceDevice(framework, procEntries),
                    procEntries,
                ).sortedBy { it.controllerNumber }

            val listed = resolveInternalController(devices, manualInternalGuidProvider(), manualInternalIdProvider())
            val internal = listed.firstOrNull { it.isInternal }
            if (internal == null) held.get()?.incomplete = true
            // A failed read says nothing about the pad.
            if (procEntries.isNotEmpty()) builtIn.note(procEntries.firstOrNull { it.path == internal?.path })
            listed
        }

    // Once per poll: keep what this read says about an unlisted handheld's vendor. Read before
    // anything is resolved, so this very poll already uses it.
    internal fun rememberLearnedVendor(procEntries: List<ProcInputEntry>) {
        val learned = learnedVendorProvider()
        val next = handheldSnapshot(procEntries).learnedVendor
        if (next != learned) {
            onLearnedVendorChanged(next)
        }
    }

    /**
     * Pads the running daemon forwards and has hidden from Android: Controller 1's source and the
     * Controllers 2–4 extra sources. Android no longer lists them, but they are connected and in use,
     * so they are listed from /proc. A pad that disconnects drops out of /proc and so out of here.
     */
    internal fun hiddenSourceDevice(
        resolved: List<ControllerDevice>,
        procEntries: List<ProcInputEntry>,
    ): List<ControllerDevice> {
        if (!mirrorRunningProvider()) {
            return emptyList()
        }
        return (listOfNotNull(hiddenSourcePathProvider()) + hiddenExtraSourcesProvider())
            .distinct()
            .mapNotNull { path -> hiddenDeviceAt(path, resolved, procEntries) }
    }

    private fun hiddenDeviceAt(
        hiddenSource: String,
        resolved: List<ControllerDevice>,
        procEntries: List<ProcInputEntry>,
    ): ControllerDevice? {
        if (resolved.any { it.path == hiddenSource } || pathExists(hiddenSource)) {
            return null
        }
        val entry = procEntries.firstOrNull { it.path == hiddenSource } ?: return null
        return ControllerDevice(
            name = entry.name,
            path = entry.path,
            guid = guidOf(entry.vendorId, entry.productId),
            controllerNumber = 0,
            handlers = entry.handlers,
            isInternal = false,
            isKnownInternal = false,
            hideNodePath = entry.path,
            // The mirror is running, so this is the path the wizard sees the pad through.
            mappingKey = resolveMappingKey(entry, procEntries)?.withPad(resolveStableId(entry, procEntries)),
            // Same answer the pad got before it was hidden: a favourite being mirrored must still
            // be recognised as the favourite, or the supervisor would stop it on the next tick.
            stableId = resolveStableId(entry, procEntries),
        )
    }

    // Decides which controller is the internal one:
    //  1. The user's manual pick wins, if its controller is connected — even over a recognised
    //     signature, so the auto-detection can always be overridden just in case.
    //  2. Otherwise the built-in pad of a listed (or inferred) handheld, see HandheldProfiles.kt.
    //  Otherwise none is: guessing could treat an external controller as the built-in one.
    internal fun resolveInternalController(
        devices: List<ControllerDevice>,
        manualGuid: String?,
        manualId: String? = null,
    ): List<ControllerDevice> {
        if (devices.isEmpty()) {
            return devices
        }

        val manualMatch =
            manualInternalMatch(devices, manualGuid, manualId)
        if (manualMatch != null) {
            return devices.map { device -> device.copy(isInternal = device.path == manualMatch.path) }
        }

        // Recognised built-in pads are already marked.
        return devices
    }

    // A saved stable id names one pad. A guid-only pick, from before ids were stored, prefers the
    // recognised built-in among pads that share the guid, then the first of those.
    private fun manualInternalMatch(
        devices: List<ControllerDevice>,
        manualGuid: String?,
        manualId: String?,
    ): ControllerDevice? {
        if (!manualId.isNullOrBlank()) {
            return devices.firstOrNull { sameStableId(it.stableId, manualId) }
        }
        val guid = manualGuid ?: return null
        val matches = devices.filter { it.guid == guid }
        return matches.firstOrNull { it.isKnownInternal } ?: matches.firstOrNull()
    }

    // Some handhelds (e.g. the Odin) re-expose any active controller as a virtual HID node
    // carrying the handheld's own vendor id, for game-compatibility reasons. Such a mirrored
    // node always has a "twin" proc entry with the same name on a real, non-quirk vendor id
    // (e.g. the actual Bluetooth identity). The genuine internal controller has no such twin,
    // so this distinguishes it from a mirrored external controller. Only relevant when a
    // mirroring-quirk device is actually present; otherwise there is nothing to disambiguate.
    internal fun computeMirroredNames(procEntries: List<ProcInputEntry>): Set<String> {
        val firmwareVendors = handheldSnapshot(procEntries).firmwareVendors
        val hasQuirkDevice = procEntries.any { it.vendorId in firmwareVendors }
        if (!hasQuirkDevice) {
            return emptySet()
        }
        return procEntries
            .filter { it.vendorId !in firmwareVendors }
            .map { it.name.lowercase() }
            .toSet()
    }

    /**
     * The identity a saved mapping is keyed on.
     *
     * The device we resolve for an external controller is the firmware's quirk twin, and every twin
     * carries the same vendor:product — so keying a mapping on it would hand the second pad the
     * first pad's mapping. The real controller keeps its own /proc entry under the same name (its
     * /dev node is gone, which is why it is filtered out everywhere else), and that entry has its
     * true vendor:product. Two pads of one model can share the name while in different modes, so
     * the twin is paired to its own real entry as [resolveStableId] does. Returns null when no such
     * entry exists, which is the normal case for the internal controller.
     */
    internal fun resolveMappingKey(
        source: ProcInputEntry,
        entries: List<ProcInputEntry>,
    ): MappingKey? {
        val handheld = handheldSnapshot(entries)
        val real =
            if (handheld.isFirmwareVendor(source.vendorId)) {
                pairedRealEntry(source, entries)
            } else {
                source
            } ?: return null
        if (handheld.isFirmwareVendor(real.vendorId) || real.vendorId == 0) return null
        return MappingKey.of(real.vendorId, real.productId)
    }

    /**
     * Resolve every framework candidate to its own /dev node.
     *
     * Two pads of the same model look identical to the framework and both match the same nodes by
     * name, so resolving each on its own handed both the first node and one of them vanished from
     * the list. Each node is given out once instead, in enumeration order on both sides.
     */
    internal fun resolveControllerDevices(
        candidates: List<ControllerCandidate>,
        entries: List<ProcInputEntry>,
        mirroredNames: Set<String>,
    ): List<ControllerDevice> {
        val taken = mutableSetOf<String>()
        val devices =
            candidates.mapNotNull { candidate ->
                resolveControllerDevice(candidate, entries, mirroredNames, taken)
                    ?.also { taken += it.path }
            }
        return disambiguateStableIds(devices, entries).map { device ->
            val model = device.mappingKey ?: return@map device
            device.copy(mappingKey = model.withPad(device.stableId))
        }
    }

    /**
     * Two listed pads must not share one stable id. That happens when a twin inherits the only
     * remaining same-name MAC, or when both pads fall back to the model and name.
     *
     * The node that actually carries the MAC keeps the id, else the oldest node. Every other node
     * gets `model/name/<name>/<n>`, numbered from 2 in input order. Not the input number itself: the
     * kernel hands out a new one on every reconnect, so a slot saved against it would never match
     * again. An ordinal stays put while the same pads reconnect.
     */
    internal fun disambiguateStableIds(
        devices: List<ControllerDevice>,
        entries: List<ProcInputEntry>,
    ): List<ControllerDevice> {
        val groups = devices.filter { !it.stableId.isNullOrBlank() }.groupBy { it.stableId!! }
        if (groups.values.none { it.size > 1 }) {
            return devices
        }
        val renamed = mutableMapOf<String, String>()
        groups.values.filter { it.size > 1 }.forEach { members ->
            val id = members.first().stableId!!
            val withEntries =
                members
                    .mapNotNull { device -> entries.firstOrNull { it.path == device.path }?.let { device to it } }
                    .sortedBy { (_, entry) -> entry.inputNumber }
            val keeper =
                withEntries.firstOrNull { (_, entry) ->
                    entry.uniq.isNotBlank() && sameStableId(id, "uniq/${entry.uniq.lowercase()}")
                } ?: withEntries.firstOrNull() ?: return@forEach
            var ordinal = 2
            withEntries.filter { it !== keeper }.forEach { (device, entry) ->
                val model = String.format(Locale.ROOT, "%04x:%04x", entry.vendorId, entry.productId)
                renamed[device.path] = "$model/name/${entry.name.lowercase()}/${ordinal++}"
            }
        }
        return devices.map { device ->
            val stableId = renamed[device.path] ?: return@map device
            val mappingKey = device.mappingKey?.model()?.withPad(stableId) ?: device.mappingKey
            device.copy(stableId = stableId, mappingKey = mappingKey)
        }
    }

    /**
     * Which physical controller a node belongs to, for the favourite (see [ControllerDevice.stableId]).
     *
     * The node we mirror is usually the firmware's twin, which carries no MAC, serial or port of its
     * own, so the identity is read off the real pad's /proc entry behind it. Strongest first:
     *  - `uniq`: the Bluetooth MAC, or the USB serial for a pad that reports one. Kept WITHOUT the
     *    model: many pads change vendor:product with their mode switch (Switch / D-input / X-input),
     *    and a favourite must survive that. The MAC or serial alone already names the pad.
     *  - `phys`: the USB port path. What a 2.4 GHz dongle without a serial is left with — it tells two
     *    identical dongles apart, but moves with the port: plugged in elsewhere, it is a new pad.
     *  - the model and name: says nothing two identical pads would not share.
     */
    internal fun resolveStableId(
        source: ProcInputEntry,
        entries: List<ProcInputEntry>,
    ): String {
        val real =
            if (handheldSnapshot(entries).isFirmwareVendor(source.vendorId)) {
                pairedRealEntry(source, entries) ?: source
            } else {
                source
            }
        val model = String.format(Locale.ROOT, "%04x:%04x", real.vendorId, real.productId)
        return when {
            real.uniq.isNotBlank() -> "uniq/${real.uniq.lowercase()}"
            real.phys.isNotBlank() -> "$model/phys/${real.phys}"
            else -> "$model/name/${real.name.lowercase()}"
        }
    }

    /**
     * The real pad behind a firmware twin.
     *
     * With one pad of a given name the answer is simply that pad. With several, the name cannot say
     * which is which; what can is that the firmware publishes a twin right after the pad it copies
     * (input69 -> input70), so each twin is paired with the latest real entry created before it.
     */
    internal fun pairedRealEntry(
        twin: ProcInputEntry,
        entries: List<ProcInputEntry>,
    ): ProcInputEntry? {
        val name = twin.name.lowercase()
        val handheld = handheldSnapshot(entries)
        val reals =
            entries.filter {
                !handheld.isFirmwareVendor(it.vendorId) && it.vendorId != 0 && it.name.lowercase() == name
            }
        val twins =
            entries
                .filter {
                    handheld.isFirmwareVendor(it.vendorId) &&
                        handheld.builtInProfile(it.vendorId, it.productId)?.builtInIdIsReserved != true &&
                        it.name.lowercase() == name
                }.sortedBy { it.inputNumber }
        // One real and one twin is the ordinary pairing, even when that real's node is still up.
        // Two twins must not both inherit the only remaining real.
        if (reals.size <= 1 && twins.size <= 1) {
            return reals.firstOrNull()
        }
        if (reals.isEmpty()) {
            return null
        }
        val unpaired = reals.sortedBy { it.inputNumber }.toMutableList()
        for (current in twins) {
            val match = unpaired.lastOrNull { it.inputNumber < current.inputNumber } ?: unpaired.firstOrNull()
            if (match != null) {
                unpaired.remove(match)
            }
            if (current.path == twin.path) {
                return match
            }
        }
        return null
    }

    internal fun resolveControllerDevice(
        candidate: ControllerCandidate,
        entries: List<ProcInputEntry>,
        mirroredNames: Set<String>,
        taken: Set<String> = emptySet(),
    ): ControllerDevice? {
        val handheld = handheldSnapshot(entries)
        val firmwareVendors = handheld.firmwareVendors
        // A reserved built-in id is never given to a twin by any listed handheld, so the candidate
        // carrying one is that built-in pad even if this /proc read raced its entry.
        val candidateHasDistinctInternalId =
            HANDHELD_PROFILES.any {
                it.builtInIdIsReserved && it.matchesBuiltInPad(candidate.vendorId, candidate.productId)
            }
        val candidates =
            entries.filter { entry ->
                if (entry.path in taken || !pathExists(entry.path)) {
                    return@filter false
                }

                matches(entry, candidate, handheld, candidateHasDistinctInternalId)
            }

        return candidates
            .sortedWith(
                compareByDescending<ProcInputEntry> {
                    candidate.vendorId !in firmwareVendors &&
                        it.vendorId == candidate.vendorId &&
                        it.productId == candidate.productId
                }.thenByDescending { it.bus == BUS_BLUETOOTH }
                    .thenByDescending { it.bus == BUS_USB && it.vendorId !in firmwareVendors }
                    .thenBy { handheld.builtInProfile(it.vendorId, it.productId) != null }
                    .thenBy { it.eventNumber },
            ).firstOrNull()
            ?.let { toDevice(it, candidate, handheld, entries, mirroredNames) }
    }

    /** Whether [entry] could be the node of [candidate], the device as Android names it. */
    private fun matches(
        entry: ProcInputEntry,
        candidate: ControllerCandidate,
        handheld: HandheldSnapshot,
        candidateHasDistinctInternalId: Boolean,
    ): Boolean {
        val firmwareVendors = handheld.firmwareVendors
        val sameIds = entry.vendorId == candidate.vendorId && entry.productId == candidate.productId
        // A reserved built-in ID identifies its node even when an external pad shares its name.
        val builtIn = handheld.builtInProfile(entry.vendorId, entry.productId)
        if (candidateHasDistinctInternalId || builtIn?.builtInIdIsReserved == true) {
            return sameIds
        }

        val sameVendorProduct =
            sameIds &&
                candidate.vendorId != 0 &&
                candidate.productId != 0 &&
                candidate.vendorId !in firmwareVendors &&
                entry.vendorId !in firmwareVendors
        val sameName = entry.name.lowercase() == candidate.name.lowercase()
        // Android already named this device's node. Two pads of one model share a name.
        if (candidate.path.isNotBlank()) {
            return entry.path == candidate.path
        }
        // Two pads of one model share a name and ids. The MAC is what tells them apart.
        val samePad =
            candidate.uniqueId.isBlank() ||
                entry.uniq.equals(candidate.uniqueId, ignoreCase = true)
        return samePad && (sameVendorProduct || sameName)
    }

    private fun toDevice(
        entry: ProcInputEntry,
        candidate: ControllerCandidate,
        handheld: HandheldSnapshot,
        entries: List<ProcInputEntry>,
        mirroredNames: Set<String>,
    ): ControllerDevice {
        val profile = handheld.builtInProfile(entry.vendorId, entry.productId)
        val isInternal =
            profile != null &&
                (profile.builtInIdIsReserved || entry.name.lowercase() !in mirroredNames)
        return ControllerDevice(
            name = entry.name,
            path = entry.path,
            guid = candidate.guid,
            controllerNumber = candidate.controllerNumber,
            handlers = entry.handlers,
            isInternal = isInternal,
            isKnownInternal = isInternal,
            nintendoLayout = isInternal && entry.productId in profile.nintendoLayoutProductIds,
            hideNodePath =
                if (isInternal) {
                    null
                } else {
                    resolveHideNodePath(
                        entry,
                        candidate.name.lowercase(),
                        entries,
                        handheld,
                    )
                },
            // Only an external controller gets one: the internal pad IS the quirk vendor, so
            // it has no separate real entry to point at, and it is never the one remapped.
            mappingKey = if (isInternal) null else resolveMappingKey(entry, entries),
            stableId = if (isInternal) null else resolveStableId(entry, entries),
        )
    }

    // Hide the firmware's copy: either the resolved source itself or its separate twin.
    private fun resolveHideNodePath(
        source: ProcInputEntry,
        normalizedName: String,
        entries: List<ProcInputEntry>,
        handheld: HandheldSnapshot,
    ): String? {
        if (handheld.isFirmwareVendor(source.vendorId)) {
            return source.path
        }
        // Only this pad's own twin: with two same-name pads, the other pad's twin is that pad's node,
        // and hiding it would cut the other pad off.
        val twins =
            entries.filter { entry ->
                handheld.isFirmwareVendor(entry.vendorId) &&
                    handheld.builtInProfile(entry.vendorId, entry.productId)?.builtInIdIsReserved != true &&
                    entry.name.lowercase() == normalizedName &&
                    pairedRealEntry(entry, entries)?.path == source.path
            }
        twins.firstOrNull { pathExists(it.path) }?.let { return it.path }
        // A twin still in /proc but out of /dev is one the running mirror hid: it is still the node to
        // hide, and answering anything else would read as "hide something new" and restart the mirror.
        if (twins.isNotEmpty()) {
            return twins.first().path
        }
        // No twin: the firmware left this pad on its real node — the Odin republishes only one
        // external pad at a time, so with two connected the other keeps its own node. That node IS
        // what games list, so it is the one to hide. Only on a handheld that republishes pads at all:
        // elsewhere a pad's own node is simply how it is listed, and nothing would ever restore it.
        return if (entries.any { handheld.isFirmwareVendor(it.vendorId) }) source.path else null
    }

    internal fun parseProcInputBlock(block: String): ProcInputEntry? {
        val identityMatch =
            PROC_IDENTITY
                .find(block)
                ?: return null
        val name = PROC_NAME.find(block)?.groupValues?.getOrNull(1) ?: return null
        val handlersLine = PROC_HANDLERS.find(block)?.groupValues?.getOrNull(1) ?: return null
        val eventName = EVENT_NODE.find(handlersLine)?.value ?: return null
        // `[^\n]*`, not `.+`: an empty value is the normal case, and `\s*` would run on into the
        // next line and read that as the value.
        val phys =
            PROC_PHYS
                .find(block)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                .orEmpty()
        val uniq =
            PROC_UNIQ
                .find(block)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                .orEmpty()
        val inputNumber =
            PROC_INPUT_NUMBER
                .find(block)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()

        return ProcInputEntry(
            name = name,
            handlers = handlersLine.split(SPACES).filter { it.isNotBlank() },
            path = "/dev/input/$eventName",
            eventName = eventName,
            bus = identityMatch.groupValues[1].toInt(16),
            vendorId = identityMatch.groupValues[2].toInt(16),
            productId = identityMatch.groupValues[3].toInt(16),
            version = identityMatch.groupValues[4].toIntOrNull(16) ?: 0,
            keyBits = capabilityBits(block, PROC_KEY_BITS),
            absBits = capabilityBits(block, PROC_ABS_BITS),
            phys = phys,
            uniq = uniq,
            inputNumber = inputNumber ?: Int.MAX_VALUE,
        )
    }

    private fun isPhysicalGameController(device: InputDevice?): Boolean {
        device ?: return false
        if (device.isVirtual) return false

        val sources = device.sources
        val hasControllerSource =
            sources.hasSource(InputDevice.SOURCE_GAMEPAD) ||
                sources.hasSource(InputDevice.SOURCE_JOYSTICK)
        if (!hasControllerSource) return false

        val hasControllerButtons = device.hasKeys(*CONTROLLER_BUTTONS).any { it }
        val hasControllerAxes =
            device.motionRanges.any { range ->
                CONTROLLER_AXES.contains(range.axis)
            }
        return hasControllerButtons || hasControllerAxes
    }

    internal data class ProcInputEntry(
        val name: String,
        val handlers: List<String>,
        val path: String,
        val eventName: String,
        val bus: Int,
        val vendorId: Int,
        val productId: Int,
        val version: Int = 0,
        val keyBits: Set<Int> = emptySet(),
        val absBits: Set<Int> = emptySet(),
        val phys: String = "",
        val uniq: String = "",
        // The N of the kernel's inputN, which only grows: the order the devices were created in.
        val inputNumber: Int = Int.MAX_VALUE,
    ) {
        val eventNumber: Int
            get() = eventName.removePrefix("event").toIntOrNull() ?: Int.MAX_VALUE

        val hasPadButtons: Boolean
            get() = keyBits.any { it in PAD_BUTTONS }
    }
}

internal data class ControllerCandidate(
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val controllerNumber: Int,
    val guid: String,
    val uniqueId: String = "",
    val path: String = "",
)

private fun InputDevice.toCandidate(listed: FrameworkDevice? = null): ControllerCandidate =
    ControllerCandidate(
        name = name,
        vendorId = vendorId,
        productId = productId,
        controllerNumber = controllerNumber,
        guid = getGuid(),
        uniqueId = listed?.uniqueId.orEmpty(),
        path = listed?.path.orEmpty(),
    )

private fun InputDevice.getGuid(): String = guidOf(vendorId, productId)

// Controller GUID from vendor + product only — matches InputDevice.getGuid() so a device
// re-materialised from /proc keeps the same identity the framework had assigned it.
internal fun guidOf(
    vendorId: Int,
    productId: Int,
): String = String.format(Locale.ROOT, "%016x%016x", productId, vendorId)

private fun Int.hasSource(source: Int): Boolean = (this and source) == source

// BTN_JOYSTICK up to the last of the BTN_GAMEPAD codes.
private val PAD_BUTTONS = 0x120..0x13e

private val NUMBERED_PAD = Regex("/name/(.+)/(\\d{1,3})$")

// One device in /proc/bus/input/devices, a field at a time.
private val BLANK_LINE = Regex("\\n\\s*\\n")
private val PROC_IDENTITY =
    Regex("I: Bus=([0-9A-Fa-f]+) Vendor=([0-9A-Fa-f]+) Product=([0-9A-Fa-f]+)(?: Version=([0-9A-Fa-f]+))?")
private val PROC_NAME = Regex("N: Name=\"([^\"]+)\"")
private val PROC_HANDLERS = Regex("H: Handlers=(.+)")
private val EVENT_NODE = Regex("\\bevent\\d+\\b")
private val PROC_PHYS = Regex("P: Phys=([^\\n]*)")
private val PROC_UNIQ = Regex("U: Uniq=([^\\n]*)")
private val PROC_INPUT_NUMBER = Regex("S: Sysfs=\\S*/input(\\d+)\\s*$", RegexOption.MULTILINE)
private val SPACES = Regex("\\s+")
private val PROC_KEY_BITS = Regex("B: KEY=(.+)")
private val PROC_ABS_BITS = Regex("B: ABS=(.+)")

private fun capabilityBits(
    block: String,
    pattern: Regex,
): Set<Int> =
    pattern
        .find(block)
        ?.groupValues
        ?.getOrNull(1)
        ?.let(::parseCapabilityBits)
        ?: emptySet()
