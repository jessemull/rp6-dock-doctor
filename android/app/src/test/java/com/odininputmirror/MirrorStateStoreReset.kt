package com.odininputmirror

import kotlinx.coroutines.flow.MutableStateFlow

/** [MirrorStateStore] is process-wide, so what one test published would otherwise answer for the next. */
internal fun forgetPublishedState() {
    val field = MirrorStateStore::class.java.getDeclaredField("_snapshot")
    field.isAccessible = true
    @Suppress("UNCHECKED_CAST")
    (field.get(MirrorStateStore) as MutableStateFlow<Any?>).value = null
    MirrorStateStore.publishProblem(null)
    MirrorStateStore.publishUndoReport(null)
    MirrorStateStore.publishBluetoothRestartFailed(false)
    MirrorStateStore.publishBatteries(emptyMap())
}
