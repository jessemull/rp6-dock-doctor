package com.odininputmirror

import android.content.Context
import com.odininputmirror.domain.supervisor.PadAnnouncer.Notice

// Android shows no more than two lines of an app's toast.
private const val MAX_LINES = 2

/** One line for each notice while they fit, else how many controllers came and how many went. */
internal fun List<Notice>.toastText(context: Context): String {
    if (size <= MAX_LINES) return joinToString("\n") { it.text(context) }
    return listOf(
        filterIsInstance<Notice.Left>() to R.plurals.pads_left_notice,
        filterIsInstance<Notice.Joined>() to R.plurals.pads_joined_notice,
    ).filter { (notices, _) -> notices.isNotEmpty() }
        .joinToString("\n") { (notices, counted) ->
            notices.singleOrNull()?.text(context)
                ?: context.resources.getQuantityString(counted, notices.size, notices.size)
        }
}

/** What the log calls it: a class name is another word in a release build, and the pad's name stays out. */
internal fun Notice.logWord(): String =
    when (this) {
        is Notice.Joined -> "joined"
        is Notice.Left -> "left"
        is Notice.Low -> "battery low"
    }

private fun Notice.text(context: Context): String =
    when (this) {
        is Notice.Joined -> context.getString(R.string.pad_joined_notice, name, player)
        is Notice.Left -> context.getString(R.string.pad_left_notice, name)
        is Notice.Low -> context.getString(R.string.pad_battery_low_notice, name, percent)
    }
