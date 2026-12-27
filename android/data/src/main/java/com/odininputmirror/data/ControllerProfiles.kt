package com.odininputmirror.data

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerIdentity
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.FaceSide
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.ResolvedProfile
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.compileBindings
import com.odininputmirror.domain.profile.faceLink
import com.odininputmirror.domain.profile.identitySources
import com.odininputmirror.domain.profile.migrateLegacy
import com.odininputmirror.domain.profile.resolveGamepadProfile
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MappingRepository
import com.odininputmirror.domain.repository.ProfileRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * The binding table for whichever controller is about to be mirrored, worked out fresh each push.
 *
 * Reads the live layouts, carries an old-editor mapping over once, picks the profile in force and
 * compiles it with the user's remaps. Nothing it computes is stored except what the user made, so a
 * database refresh, a new firmware twin or a different bus is picked up by the next push.
 */
internal class ControllerProfiles(
    private val databaseLines: () -> Sequence<String>,
    private val devices: InputDeviceRepository,
    private val profiles: ProfileRepository,
    private val legacy: MappingRepository,
    private val warn: (String) -> Unit = {},
) {
    // The bundled database cannot change while the app runs, so one lookup per pad is enough.
    private val databaseHits = ConcurrentHashMap<ControllerIdentity, Pair<String, SdlMapping>>()
    private val databaseMisses: MutableSet<ControllerIdentity> = ConcurrentHashMap.newKeySet()

    // What the last push resolved for each pad, for the controller card and the wizard's prefill.
    private val lastResolved = ConcurrentHashMap<MappingKey, ResolvedProfile>()

    /** The profile source the last push used for [key]; null before any push could resolve one. */
    fun lastSource(key: MappingKey): ProfileSource? = lastResolved[key]?.source

    /** The whole profile the last push used for [key]. */
    fun lastProfile(key: MappingKey): ResolvedProfile? = lastResolved[key]

    /** Drop what earlier pushes resolved, after the profiles they came from were deleted. */
    fun forgetResolved() = lastResolved.clear()

    /**
     * Where each named face button sits on the pad behind [key]. Empty when the database has no
     * entry or the pad's layout cannot place all four.
     */
    fun faceSides(key: MappingKey): Map<GamepadRole, FaceSide> = faceLink(key).sides

    /** Screen names of the face buttons, and the profile role each of those buttons fills. */
    fun faceLink(key: MappingKey): FaceLink {
        val mapping = database(key)?.second ?: return FaceLink.NONE
        val layout = devices.sourceTraits(key)?.let { Layout(it.keys, it.axes) } ?: return FaceLink.NONE
        return faceLink(mapping, layout)
    }

    fun bindingsFor(
        key: MappingKey,
        sourcePath: String,
        /** False gives the controller's own meaning, which the setup screen navigates by. */
        withRemaps: Boolean = true,
    ): ControllerMapping {
        // Without either layout nothing can be resolved honestly: forward everything untouched, and
        // leave migration for a push that can see both.
        val target = devices.targetTraits() ?: return ControllerMapping()
        val read = devices.readNodeLayout(sourcePath) ?: return ControllerMapping()
        val targetLayout = Layout(target.keys, target.axes)
        val slots = mappingSlots(target)

        migrateIfNeeded(key, slots, read, targetLayout)

        val resolved =
            resolveGamepadProfile(
                read = read,
                real = devices.sourceTraits(key)?.let { Layout(it.keys, it.axes) },
                target = targetLayout,
                users = profiles.users(key),
                database = { database(key) },
                twinPassesCodesThrough = devices.twinPassesCodesThrough(),
            )
        return compile(key, resolved, read, targetLayout, slots, withRemaps)
    }

    /**
     * The table for a pad playing as Player 2, 3 or 4: the same profile and remaps, compiled onto
     * the Dock Pad's layout instead of the built-in pad's. A twin in the built-in pad's layout is
     * read as it is for Player 1.
     */
    fun dockPadBindingsFor(
        key: MappingKey,
        sourcePath: String,
        withRemaps: Boolean = true,
    ): ControllerMapping {
        val read = devices.readNodeLayout(sourcePath) ?: return ControllerMapping()
        val targetLayout = Layout(DOCK_PAD_TRAITS.keys, DOCK_PAD_TRAITS.axes)
        val slots = mappingSlots(DOCK_PAD_TRAITS)
        migrateIfNeeded(key, slots, read, targetLayout)
        val builtIn = devices.targetTraits()?.let { Layout(it.keys, it.axes) }
        val resolved =
            resolveGamepadProfile(
                read = read,
                real = devices.sourceTraits(key)?.let { Layout(it.keys, it.axes) },
                target = Layout(DOCK_PAD_TRAITS.keys, DOCK_PAD_TRAITS.axes),
                users = profiles.users(key),
                database = { database(key) },
                twin = builtIn != null && read == builtIn,
                twinPassesCodesThrough = devices.twinPassesCodesThrough(),
            )
        return compile(key, resolved, read, targetLayout, slots, withRemaps)
    }

    private fun compile(
        key: MappingKey,
        resolved: ResolvedProfile,
        read: Layout,
        target: Layout,
        slots: List<MappingSlot>,
        withRemaps: Boolean,
    ): ControllerMapping {
        if (withRemaps) lastResolved[key] = resolved
        val named = resolved.mapping?.resolve(resolved.layout ?: read).orEmpty()
        // Roles the profile does not name still get their own code as a source, so a remap reaches
        // them too — unless that code already plays another role in the profile.
        val claimed = named.values.toSet()
        val unnamed = identitySources(slots).filter { (role, ref) -> role !in named && ref !in claimed }
        val sources: Map<GamepadRole, ControlRef> = unnamed + named
        val remaps = if (withRemaps) profiles.remaps(key) else Remaps()
        return compileBindings(sources, slots, remaps, read, target)
    }

    // What the old seeder would have written for this pad: the database entry over the REAL pad.
    private fun databaseDefaultRows(
        key: MappingKey,
        slots: List<MappingSlot>,
    ): Set<Binding> {
        val mapping = database(key)?.second ?: return emptySet()
        val real = devices.sourceTraits(key)?.let { Layout(it.keys, it.axes) } ?: return emptySet()
        return compileBindings(mapping.resolve(real), slots, Remaps()).bindings.toSet()
    }

    private fun database(key: MappingKey): Pair<String, SdlMapping>? {
        val identity = devices.identity(key) ?: return null
        databaseHits[identity]?.let { return it }
        if (identity in databaseMisses) return null
        val entry = GameControllerDb(databaseLines()).lookup(identity)
        if (entry == null) {
            databaseMisses += identity
            return null
        }
        return (entry.name to entry.mapping).also { databaseHits[identity] = it }
    }

    private fun migrateIfNeeded(
        key: MappingKey,
        slots: List<MappingSlot>,
        read: Layout,
        target: Layout,
    ) {
        if (profiles.isMigrated(key)) return
        var old = legacy.get(key)
        if (read == target && !old.isEmpty) {
            // On a twin that already speaks the internal layout, the old table was most likely the
            // database default, seeded and then edited (which cleared the seeded mark). Its default
            // rows are the very double translation this redesign removes: drop them, and carry over
            // only what the user added on top.
            val defaults = databaseDefaultRows(key, slots)
            old = ControllerMapping(old.bindings.filterNot { it in defaults })
        }
        val migrated = migrateLegacy(old, legacy.isSeeded(key), slots, read, target)
        if (migrated != null) {
            migrated.profile?.let { profiles.saveUser(key, it) }
            if (!migrated.remaps.isEmpty) profiles.saveRemaps(key, migrated.remaps)
            if (migrated.lost > 0) {
                warn(
                    "Migrating ${DiagnosticsReport.maskAddresses(
                        key.value,
                    )}: ${migrated.lost} binding(s) could not be carried over",
                )
            }
        }
        profiles.markMigrated(key, migrated?.lost ?: 0)
        legacy.clear(key)
    }
}
