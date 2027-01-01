package com.odininputmirror.data

import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerIdentity
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.ResolvedProfile
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.compileBindings
import com.odininputmirror.domain.profile.faceLink
import com.odininputmirror.domain.profile.identitySources
import com.odininputmirror.domain.profile.resolveGamepadProfile
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.ProfileRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * The binding table for whichever controller is about to be mirrored, worked out fresh each push.
 *
 * Reads the live layouts, picks the profile in force and compiles it with the user's remaps. Nothing
 * it computes is stored except what the user made, so a
 * database refresh, a new firmware twin or a different bus is picked up by the next push.
 */
internal class ControllerProfiles(
    databaseLines: () -> Sequence<String>,
    private val devices: InputDeviceRepository,
    private val profiles: ProfileRepository,
) {
    // The bundled database cannot change while the app runs, so it is read once and looked up once per pad.
    private val gameControllerDb by lazy { GameControllerDb(databaseLines()) }
    private val databaseHits = ConcurrentHashMap<ControllerIdentity, Pair<String, SdlMapping>>()
    private val databaseMisses: MutableSet<ControllerIdentity> = ConcurrentHashMap.newKeySet()

    // Where the profile the last push used for each pad came from, for the controller card.
    private val lastSources = ConcurrentHashMap<MappingKey, ProfileSource>()

    /** The profile source the last push used for [key]; null before any push could resolve one. */
    fun lastSource(key: MappingKey): ProfileSource? = lastSources[key]

    /** Whether a profile the user made is in force for [key] on the node behind [sourcePath]. */
    fun playsUserProfile(
        key: MappingKey,
        sourcePath: String,
    ): Boolean {
        val read = devices.readNodeLayout(sourcePath) ?: return false
        val builtIn = devices.targetTraits()?.let { Layout(it.keys, it.axes) }
        val twin = builtIn != null && read == builtIn
        val translated = twin && !devices.twinPassesCodesThrough()
        return !translated && profiles.users(key).any { it.fingerprint == read }
    }

    /** Drop what earlier pushes resolved, after the profiles they came from were deleted. */
    fun forgetResolved() = lastSources.clear()

    /**
     * The profile a push for [key] would use, as Player 1 or a Dock Pad alike, without counting as one:
     * [lastSource] stays what was really pushed. Null when the node cannot be read.
     */
    fun profileFor(
        key: MappingKey,
        sourcePath: String,
    ): ResolvedProfile? {
        val read = devices.readNodeLayout(sourcePath) ?: return null
        val builtIn = devices.targetTraits()?.let { Layout(it.keys, it.axes) }
        return resolve(key, read, twin = builtIn != null && read == builtIn)
    }

    private fun resolve(
        key: MappingKey,
        read: Layout,
        twin: Boolean,
    ): ResolvedProfile =
        resolveGamepadProfile(
            read = read,
            real = devices.sourceTraits(key)?.let { Layout(it.keys, it.axes) },
            users = profiles.users(key),
            database = { database(key) },
            twin = twin,
            twinPassesCodesThrough = devices.twinPassesCodesThrough(),
        )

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
        // Without either layout nothing can be resolved honestly: forward everything untouched.
        val target = devices.targetTraits() ?: return ControllerMapping()
        val read = devices.readNodeLayout(sourcePath) ?: return ControllerMapping()
        val targetLayout = Layout(target.keys, target.axes)
        val slots = mappingSlots(target)

        val resolved = resolve(key, read, twin = read == targetLayout)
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
        val dockPad = devices.dockPadTraits()
        val targetLayout = Layout(dockPad.keys, dockPad.axes)
        val slots = mappingSlots(dockPad)
        val builtIn = devices.targetTraits()?.let { Layout(it.keys, it.axes) }
        val resolved = resolve(key, read, twin = builtIn != null && read == builtIn)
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
        if (withRemaps) lastSources[key] = resolved.source
        return compiled(resolved, read, target, slots, if (withRemaps) profiles.remaps(key) else Remaps())
    }

    /** [profile], already resolved for a pad declaring [read], with the user's remaps as they are now. */
    fun withRemaps(
        key: MappingKey,
        profile: ResolvedProfile,
        read: Layout,
        target: TargetTraits,
    ): ControllerMapping =
        compiled(profile, read, Layout(target.keys, target.axes), mappingSlots(target), profiles.remaps(key))

    private fun compiled(
        resolved: ResolvedProfile,
        read: Layout,
        target: Layout,
        slots: List<MappingSlot>,
        remaps: Remaps,
    ): ControllerMapping {
        val named = resolved.mapping?.resolve(resolved.layout ?: read).orEmpty()
        // A button the profile gives to a control with no role here must not press M1 or M2 by going
        // through unbound.
        val rearKeys = slots.filter { it.role.isRearKey }.map { it.target }
        val others = resolved.mapping?.resolveOthers(resolved.layout ?: read).orEmpty()
        val silenced = others.filter { it in rearKeys && it !in named.values }.toSet()
        // Roles the profile does not name still get their own code as a source, so a remap reaches
        // them too — unless that code already plays another role in the profile.
        val claimed = named.values.toSet() + silenced
        val unnamed =
            identitySources(slots, read, target).filter { (role, ref) -> role !in named && ref !in claimed }
        val sources: Map<GamepadRole, ControlRef> = unnamed + named
        return compileBindings(sources, slots, remaps, read, target, guessed = unnamed.keys, silenced = silenced)
    }

    private fun database(key: MappingKey): Pair<String, SdlMapping>? {
        val identity = devices.identity(key) ?: return null
        databaseHits[identity]?.let { return it }
        if (identity in databaseMisses) return null
        val entry = gameControllerDb.lookup(identity)
        if (entry == null) {
            databaseMisses += identity
            return null
        }
        return (entry.name to entry.mapping).also { databaseHits[identity] = it }
    }
}
