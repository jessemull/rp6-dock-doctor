package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.ControlRef

/** A profile the user made or imported, and the layout of the node it was written against. */
data class UserProfile(
    val mapping: SdlMapping,
    val fingerprint: Layout,
)

/** Where the profile in force came from, which is what the controller card tells the user. */
sealed interface ProfileSource {
    /** The node the daemon reads already speaks the internal pad's layout. */
    data object Firmware : ProfileSource

    data object User : ProfileSource

    data class Database(
        val name: String,
    ) : ProfileSource

    /** The user has profiles for this pad, but none for the layout it shows now. */
    data object StaleUser : ProfileSource

    /** The database knows the pad, but the node the daemon reads is not the layout it describes. */
    data object UnrecognisedLayout : ProfileSource

    data object Unknown : ProfileSource
}

/**
 * The profile in force. [mapping] null means identity: forward as the pad reports. [layout] is what
 * [mapping] must be resolved over: the node the daemon reads, or the real pad behind a twin that
 * carries the real pad's own codes.
 */
data class ResolvedProfile(
    val source: ProfileSource,
    val mapping: SdlMapping?,
    val layout: Layout?,
)

/**
 * Pick the profile for one push, never applying one to a layout it was not written for.
 *
 * @param read capabilities of the node the daemon reads (the twin, when the firmware made one)
 * @param real capabilities of the real pad, which database entries are indexed against; null if
 *   unreadable, in which case no database entry is trusted
 * @param target capabilities of the internal pad
 * @param database the database entry (name, mapping) for this pad; only called when needed
 * @param twin whether [read] is the firmware's twin of the pad rather than the pad itself
 * @param twinPassesCodesThrough whether this handheld's twins carry the real pad's own codes, so a
 *   twin is read like the real pad: its database entry, counted over [real], applies to the twin
 */
fun resolveGamepadProfile(
    read: Layout,
    real: Layout?,
    target: Layout,
    users: List<UserProfile>,
    database: () -> Pair<String, SdlMapping>?,
    twin: Boolean = read == target,
    twinPassesCodesThrough: Boolean = false,
): ResolvedProfile {
    // A twin from a firmware that translates has been translated already. Checked first: any profile
    // on top of it would translate a second time.
    if (twin && !twinPassesCodesThrough) return ResolvedProfile(ProfileSource.Firmware, null, null)

    users.firstOrNull { it.fingerprint == read }?.let {
        return ResolvedProfile(ProfileSource.User, it.mapping, read)
    }
    // A user profile for another layout (the same pad over its other connection, or before the
    // firmware republished it) does not shut the database out: if an entry fits this layout, use it.
    // "Map again" is only worth saying when nothing else applies.
    val hit = database()
    if (hit != null && real != null) {
        if (read == real) return ResolvedProfile(ProfileSource.Database(hit.first), hit.second, read)
        if (twin &&
            hit.second
                .resolve(real)
                .values
                .all { it.isDeclaredBy(read) }
        ) {
            return ResolvedProfile(ProfileSource.Database(hit.first), hit.second, real)
        }
    }
    if (users.isNotEmpty()) return ResolvedProfile(ProfileSource.StaleUser, null, null)
    if (hit == null) return ResolvedProfile(ProfileSource.Unknown, null, null)
    return ResolvedProfile(ProfileSource.UnrecognisedLayout, null, null)
}

private fun ControlRef.isDeclaredBy(layout: Layout): Boolean =
    if (kind == ControlKind.BUTTON) code in layout.keys else code in layout.axes

/** The controller card's line for where the profile in force came from. */
fun describeProfileSource(source: ProfileSource): String =
    when (source) {
        ProfileSource.Firmware -> "Translated by the console"
        ProfileSource.User -> "Your profile"
        is ProfileSource.Database -> "Database: ${source.name}"
        ProfileSource.StaleUser -> "Made for another layout. Map it again."
        ProfileSource.UnrecognisedLayout -> "Unrecognized layout. Map it."
        ProfileSource.Unknown -> "Unknown controller. Map it."
    }

/**
 * Whether the card should say the user changed this pad: a profile of theirs in force, or a remap.
 * A saved profile that resolution set aside here is not what the pad is doing, so it does not count.
 */
fun isCustomized(
    source: ProfileSource?,
    remaps: Remaps,
): Boolean = source == ProfileSource.User || !remaps.isEmpty

/**
 * Whether a profile made now could ever apply. Not on a node the firmware already translates:
 * resolution skips every profile there, so the only lever left is remaps.
 */
fun acceptsProfiles(source: ProfileSource?): Boolean = source != ProfileSource.Firmware
