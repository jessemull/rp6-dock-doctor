package com.odininputmirror.data

import android.content.SharedPreferences

/**
 * Which controllers the user switched to the symmetric drawing (D-pad on top), by mapping key. Every
 * other controller is drawn with the offset layout most pads copy. Only changes the setup screen's
 * drawing, never what a press does.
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

    fun clear() {
        prefs.edit().remove(KEY_SYMMETRIC).apply()
    }

    private fun symmetric(): Set<String> = prefs.getStringSet(KEY_SYMMETRIC, emptySet()).orEmpty()

    companion object {
        const val PREFS = "pad_layouts"
        private const val KEY_SYMMETRIC = "symmetric"
    }
}
