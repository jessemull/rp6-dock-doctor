package com.odininputmirror.data

import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.repository.InputDeviceRepository

/** What the setup screens ask about a controller. Never throws: a failure is logged and is a null answer. */
internal class PadReader(
    private val devices: InputDeviceRepository,
    private val profiles: ControllerProfiles,
) {
    /**
     * How Player [player]'s controller, read from [sourcePath], plays: with no remaps, what the setup
     * screen navigates by; [withRemaps], what docked play sends. Null when either side cannot be read.
     */
    fun meaningFor(
        key: MappingKey,
        sourcePath: String,
        player: Int,
        withRemaps: Boolean = false,
    ): ControllerMeaning? =
        orLogged("read how it plays", key) {
            devices.inOneRead { readMeaning(key, sourcePath, player, withRemaps) }
        }

    private fun readMeaning(
        key: MappingKey,
        sourcePath: String,
        player: Int,
        withRemaps: Boolean,
    ): ControllerMeaning? {
        val read = devices.readNodeLayout(sourcePath) ?: return null
        val target = targetOf(player) ?: return null
        val mapping =
            if (player > 1) {
                profiles.dockPadBindingsFor(key, sourcePath, withRemaps)
            } else {
                profiles.bindingsFor(key, sourcePath, withRemaps)
            }
        return ControllerMeaning(
            mapping,
            read.axes,
            target.axes,
            mappingSlots(target),
            userProfile = profiles.playsUserProfile(key, sourcePath),
        )
    }

    /**
     * Everything the setup screens need to know about Player [player]'s controller, read from [sourcePath].
     * BLOCKS on one privileged read, or two when the built-in pad's layout is not cached yet.
     */
    fun readPad(
        key: MappingKey,
        sourcePath: String,
        player: Int,
    ): PadReading =
        devices.inOneRead {
            PadReading(
                faceLink = orLogged("place its face buttons", key) { profiles.faceLink(key) } ?: FaceLink.NONE,
                meaning = meaningFor(key, sourcePath, player),
                layout = orLogged("read its layout", key) { devices.readNodeLayout(sourcePath) },
                profile = orLogged("resolve its profile", key) { profiles.profileFor(key, sourcePath) },
            )
        }

    /**
     * How the controller in [reading] plays docked as Player [player], with the user's remaps as they are
     * now. Reads nothing more from the devices, unless the built-in pad's layout is no longer cached.
     */
    fun playing(
        key: MappingKey,
        player: Int,
        reading: PadReading,
    ): ControllerMeaning? =
        orLogged("work out how it plays", key) {
            val read = reading.layout
            val profile = reading.profile
            val target = targetOf(player)
            if (read == null || profile == null || target == null) {
                null
            } else {
                reading.meaning?.copy(mapping = profiles.withRemaps(key, profile, read, target))
            }
        }

    private fun targetOf(player: Int): TargetTraits? =
        if (player >
            1
        ) {
            devices.dockPadTraits()
        } else {
            devices.targetTraits()
        }

    private fun <T> orLogged(
        failed: String,
        key: MappingKey,
        read: () -> T?,
    ): T? =
        runCatching(read)
            .onFailure {
                AppLog.w(TAG, "Controller ${DiagnosticsReport.maskAddresses(key.value)}: could not $failed", it)
            }.getOrNull()

    private companion object {
        const val TAG = "ControllerProfiles"
    }
}
