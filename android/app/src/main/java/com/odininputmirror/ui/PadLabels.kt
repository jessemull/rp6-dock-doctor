package com.odininputmirror.ui

import androidx.compose.runtime.saveable.listSaver
import com.odininputmirror.data.PadNames
import com.odininputmirror.data.nameOf
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** A controller that can be given a name: what it is called now, and what it calls itself. */
data class RenameTarget(
    val stableId: String,
    val name: String,
    val original: String,
)

/** Keeps an open rename box through a restart of the screen. */
internal val RenameTargetSaver =
    listSaver<RenameTarget?, String>(
        save = { target -> target?.let { listOf(it.stableId, it.name, it.original) }.orEmpty() },
        restore = { (stableId, name, original) -> RenameTarget(stableId, name, original) },
    )

/** What to offer renaming for the pad [stableId], which reports [original]; null without an id to keep it by. */
internal fun renameTarget(
    stableId: String?,
    original: String,
    names: Map<String, String>,
): RenameTarget? =
    stableId?.takeIf { it.isNotBlank() }?.let { RenameTarget(it, names.nameOf(it) ?: original, original) }

/**
 * What to show for each of [pads] (stable id to reported name) whose reported name is not it, by stable
 * id: the user's own name from [names], with a tag wherever two listed pads are then called the same.
 */
internal fun padLabels(
    pads: List<Pair<String, String>>,
    names: Map<String, String>,
): Map<String, String> {
    val own = pads.mapNotNull { (id, _) -> names.nameOf(id)?.let { id to it } }.toMap()
    return own + distinctPadLabels(pads.map { (id, reported) -> id to (own[id] ?: reported) })
}

/** Call the controller [target] by [name] in the app; an empty name goes back to its own. */
internal fun PadNames.rename(
    target: RenameTarget,
    name: String,
) = set(target.stableId, name, target.original)

/** Emits after every change of a name. */
internal fun PadNames.changes(): Flow<Unit> =
    callbackFlow {
        val listener: () -> Unit = { trySend(Unit) }
        addListener(listener)
        awaitClose { removeListener(listener) }
    }.conflate()
