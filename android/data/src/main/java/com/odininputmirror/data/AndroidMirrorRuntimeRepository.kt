package com.odininputmirror.data

import android.content.Context
import android.content.SharedPreferences
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.withSeats
import com.odininputmirror.domain.repository.MirrorRuntimeRepository

class AndroidMirrorRuntimeRepository internal constructor(
    private val prefs: SharedPreferences,
) : MirrorRuntimeRepository {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(RUNTIME_PREFS, Context.MODE_PRIVATE),
    )

    override fun getRuntime(): MirrorRuntimeState =
        MirrorRuntimeState(
            source = prefs.getString(KEY_SOURCE, null),
            target = prefs.getString(KEY_TARGET, null),
            sourceGuid = prefs.getString(KEY_SOURCE_GUID, null),
            sourceStableId = prefs.getString(KEY_SOURCE_STABLE_ID, null),
            targetGuid = prefs.getString(KEY_TARGET_GUID, null),
            expectedRunning = prefs.getBoolean(KEY_EXPECTED_RUNNING, false),
            startedAt = prefs.getLong(KEY_STARTED_AT, 0L),
            startedHideNodes =
                prefs
                    .getString(KEY_STARTED_HIDE_NODES, null)
                    ?.split('\n')
                    ?.filter { it.isNotBlank() }
                    .orEmpty(),
            startedExtraPads = decodeStartedExtraPads(prefs.getString(KEY_STARTED_EXTRA_PADS, null)),
            pausedPlayerOne = decodeStartedExtraPads(prefs.getString(KEY_PAUSED_PLAYER_ONE, null)).firstOrNull(),
        )

    // Records which mirror was started. The live options are deliberately NOT written here: they are
    // the user's settings, not part of the start, and the daemon picks up any change through the
    // config generation instead.
    override fun saveStarted(
        request: MirrorStartRequest,
        startedAt: Long,
    ) {
        prefs
            .edit()
            .putString(KEY_SOURCE, request.source.ifEmpty { null })
            .putString(KEY_TARGET, request.target)
            .putString(KEY_SOURCE_GUID, request.sourceGuid)
            .putString(KEY_SOURCE_STABLE_ID, request.sourceStableId)
            .putString(KEY_PAUSED_PLAYER_ONE, request.pausedPlayerOne?.let { encodeStartedExtraPads(listOf(it)) })
            .putString(KEY_TARGET_GUID, request.targetGuid)
            .putString(KEY_STARTED_HIDE_NODES, request.hideNodes.joinToString("\n"))
            .putString(KEY_STARTED_EXTRA_PADS, encodeStartedExtraPads(request.extraPads))
            .putBoolean(KEY_EXPECTED_RUNNING, true)
            .putLong(KEY_STARTED_AT, startedAt)
            .apply()
    }

    override fun saveStartedExtraPads(pads: List<ExtraPadSlot>) {
        prefs.edit().putString(KEY_STARTED_EXTRA_PADS, encodeStartedExtraPads(pads)).apply()
    }

    override fun saveSeats(seats: MirrorSeats) {
        val state = getRuntime().withSeats(seats)
        prefs
            .edit()
            .putString(KEY_SOURCE, state.source)
            .putString(KEY_SOURCE_GUID, state.sourceGuid)
            .putString(KEY_SOURCE_STABLE_ID, state.sourceStableId)
            .putString(KEY_STARTED_HIDE_NODES, state.startedHideNodes.joinToString("\n"))
            .putString(KEY_STARTED_EXTRA_PADS, encodeStartedExtraPads(state.startedExtraPads))
            .putString(KEY_PAUSED_PLAYER_ONE, state.pausedPlayerOne?.let { encodeStartedExtraPads(listOf(it)) })
            .apply()
    }

    override fun setExpectedRunning(expectedRunning: Boolean) {
        prefs.edit().putBoolean(KEY_EXPECTED_RUNNING, expectedRunning).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}
