package com.odininputmirror.domain.model

/**
 * Which pad the user (or auto dock logic) wants driving the handheld while an external display may
 * be connected. Distinct from whether the mirror daemon is actually running: [Pending] means "stay
 * on built-in until the preferred external pad shows up."
 */
enum class PadMode {
    Handheld,
    TvPad,
    Pending,
    ;

    companion object {
        fun fromStorage(value: String?): PadMode? =
            when (value) {
                Handheld.name -> Handheld
                TvPad.name -> TvPad
                Pending.name -> Pending
                else -> null
            }
    }
}
