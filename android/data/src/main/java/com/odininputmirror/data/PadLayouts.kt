package com.odininputmirror.data

import android.content.SharedPreferences
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.FaceSide

/**
 * How the setup screen draws each controller, by mapping key: which ones the user switched to the
 * symmetric drawing (D-pad on top), every other being drawn with the offset layout most pads copy, and
 * where the face buttons sat when it was last read. Only changes the drawing, never what a press does.
 */
class PadLayouts(
    private val prefs: SharedPreferences,
) {
    fun isSymmetric(key: String): Boolean = key in symmetric()

    fun setSymmetric(
        key: String,
        symmetric: Boolean,
    ) {
        val now = symmetric()
        val next = if (symmetric) now + key else now - key
        // A copy: SharedPreferences reuses the set it hands out and can drop a write to it.
        if (next != now) prefs.edit().putStringSet(KEY_SYMMETRIC, HashSet(next)).apply()
    }

    /** The face buttons last read for [key], so its tiles start where they will end up; none if never read. */
    fun faces(key: String): FaceLink {
        val stored = prefs.getString(FACES + key, null) ?: return FaceLink.NONE
        val sides = mutableMapOf<GamepadRole, FaceSide>()
        val profileOf = mutableMapOf<GamepadRole, GamepadRole>()
        for (entry in stored.split(',')) {
            val (letter, side, role) = entry.split(':').takeIf { it.size == 3 } ?: return FaceLink.NONE
            val screen = GamepadRole.fromSdl(letter) ?: return FaceLink.NONE
            sides[screen] = FaceSide.entries.firstOrNull { it.name == side } ?: return FaceLink.NONE
            profileOf[screen] = GamepadRole.fromSdl(role) ?: return FaceLink.NONE
        }
        return FaceLink(sides, profileOf)
    }

    fun setFaces(
        key: String,
        link: FaceLink,
    ) {
        if (link == faces(key)) return
        val stored =
            link.sides.entries
                .joinToString(",") { (screen, side) ->
                    "${screen.sdlName}:${side.name}:${link.profileRole(screen).sdlName}"
                }.takeIf { it.isNotEmpty() }
        // Null removes it.
        prefs.edit().putString(FACES + key, stored).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun symmetric(): Set<String> = prefs.getStringSet(KEY_SYMMETRIC, emptySet()).orEmpty()

    companion object {
        const val PREFS = "pad_layouts"
        internal const val KEY_SYMMETRIC = "symmetric"
        private const val FACES = "faces:"

        internal fun isKey(key: String) = key == KEY_SYMMETRIC || key.startsWith(FACES)
    }
}
