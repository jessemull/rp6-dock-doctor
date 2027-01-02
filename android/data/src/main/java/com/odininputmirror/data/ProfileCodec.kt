package com.odininputmirror.data

import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.UserProfile

/** Everything stored for one controller: its user profiles, one per layout, and its remaps. */
internal data class ProfileRecord(
    val users: List<UserProfile> = emptyList(),
    val remaps: Remaps = Remaps(),
    /** False for a record a newer version wrote, which is kept as it is. */
    val writable: Boolean = true,
) {
    /** This record with [profile] in place of any profile for the same layout. */
    fun withUser(profile: UserProfile) = copy(users = users.filter { it.fingerprint != profile.fingerprint } + profile)

    fun withRemaps(remaps: Remaps) = copy(remaps = remaps)
}

/**
 * A plain-text form of [ProfileRecord], one fact per line, tab-separated:
 *
 * ```
 * v1
 * user	a:b1,b:b0	130,131	0,1,10,11
 * remap	a	b	0
 * half	lefty	-1	a	0
 * ```
 *
 * Capability codes in hex. A line that cannot be read is skipped and the rest is kept: a corrupt
 * entry costs the user that customisation, never the mirror. A record without this version's header
 * reads as empty, and one from a newer version is marked so it is not written over.
 */
internal object ProfileCodec {
    private const val HEADER = "v1"
    private val NEWER_HEADER = Regex("v([2-9]|[1-9][0-9]+)")

    fun encode(record: ProfileRecord): String =
        buildList {
            add(HEADER)
            record.users.forEach { user ->
                add(line("user", user.mapping.format(), hex(user.fingerprint.keys), hex(user.fingerprint.axes)))
            }
            record.remaps.map.forEach { (role, to) ->
                add(line("remap", role.sdlName, to.role.sdlName, to.direction.toString()))
            }
            record.remaps.halves.forEach { (from, to) ->
                add(line("half", from.role.sdlName, "${from.direction}", to.role.sdlName, "${to.direction}"))
            }
        }.joinToString("\n")

    /** Whether [text] is a record in the form this version writes. */
    fun isCurrent(text: String): Boolean = text.lineSequence().first() == HEADER

    fun decode(text: String?): ProfileRecord {
        val lines = text?.lines() ?: return ProfileRecord()
        val header = lines.firstOrNull()
        if (header != HEADER) return ProfileRecord(writable = !NEWER_HEADER.matches(header.orEmpty()))
        val users = mutableListOf<UserProfile>()
        val remaps = mutableMapOf<GamepadRole, RoleTarget>()
        val halves = mutableMapOf<RoleTarget, RoleTarget>()
        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "user" -> user(parts)?.let { users += it }
                "remap" -> remap(parts)?.let { (from, to) -> remaps[from] = to }
                "half" -> half(parts)?.let { (from, to) -> halves[from] = to }
            }
        }
        return ProfileRecord(users, Remaps(remaps, halves))
    }

    // A line that cannot be read decodes to null, and is skipped.
    private fun user(parts: List<String>): UserProfile? {
        if (parts.size != 4) return null
        val keys = codes(parts[2]) ?: return null
        val axes = codes(parts[3]) ?: return null
        return UserProfile(SdlMapping.parseFields(parts[1].split(',')), Layout(keys, axes))
    }

    private fun remap(parts: List<String>): Pair<GamepadRole, RoleTarget>? {
        if (parts.size != 4) return null
        val from = GamepadRole.fromSdl(parts[1]) ?: return null
        val to = GamepadRole.fromSdl(parts[2]) ?: return null
        val direction = parts[3].toIntOrNull()?.coerceIn(-1, 1) ?: return null
        return from to RoleTarget(to, direction)
    }

    // One direction of a stick and what it acts as.
    private fun half(parts: List<String>): Pair<RoleTarget, RoleTarget>? {
        if (parts.size != 5) return null
        val from = GamepadRole.fromSdl(parts[1])?.takeIf { it.isStick }
        val fromDirection = parts[2].toIntOrNull()?.takeIf { it == 1 || it == -1 }
        val to = GamepadRole.fromSdl(parts[3])
        val direction = parts[4].toIntOrNull()?.coerceIn(-1, 1)
        if (from == null || fromDirection == null || to == null || direction == null) return null
        return RoleTarget(from, fromDirection) to RoleTarget(to, direction)
    }

    private fun line(vararg fields: String) = fields.joinToString("\t")

    private fun hex(codes: Set<Int>) = codes.sorted().joinToString(",") { it.toString(16) }

    private fun codes(text: String): Set<Int>? =
        if (text.isEmpty()) emptySet() else text.split(',').map { it.toIntOrNull(16) ?: return null }.toSet()
}
