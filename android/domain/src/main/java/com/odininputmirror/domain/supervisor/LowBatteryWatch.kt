package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.sameStableId

/**
 * Says once that a player's battery is at [LOW_PERCENT] or less, and again only after it has been above
 * [CHARGED_PERCENT]: a level that wavers, or a controller turned off and on, is no news.
 */
internal class LowBatteryWatch {
    private val said = mutableSetOf<String>()

    /** What to say given the [players]; no more than a pop-up has lines for, the rest at the next look. */
    fun observe(players: List<PadPlayer>): List<PadAnnouncer.Notice.Low> {
        val notices = mutableListOf<PadAnnouncer.Notice.Low>()
        for (pad in players) {
            val percent = pad.battery ?: continue
            if (percent > CHARGED_PERCENT) said.removeAll { sameStableId(it, pad.stableId) }
            if (percent > LOW_PERCENT || said.any { sameStableId(it, pad.stableId) }) continue
            if (notices.size == MAX_NOTICES) break
            said += pad.stableId
            notices += PadAnnouncer.Notice.Low(pad.name, percent)
        }
        return notices
    }

    private companion object {
        const val CHARGED_PERCENT = 20
        const val MAX_NOTICES = 2
    }
}

/** At this battery level or less a controller is running low. */
const val LOW_PERCENT = 15
