package com.odininputmirror.data.pack

/** Something wrong with the shipped packs, reported as data so the app can word it. */
sealed interface PackIssue {
    /** The action catalog was rejected, so every hook is skipped. */
    data class ActionsRejected(
        val path: String,
        val fault: PackFault,
    ) : PackIssue

    data class Rejected(
        val path: String,
        val fault: PackFault,
    ) : PackIssue

    /** More than one pack names [model]; the first is used. */
    data class ModelNamedTwice(
        val model: String,
        val ids: List<String>,
    ) : PackIssue

    data class NoDevicePack(
        val model: String,
    ) : PackIssue
}

/** Why a pack file was rejected. */
sealed interface PackFault {
    data class NoVersion(
        val readsVersion: Int,
    ) : PackFault

    data class WrongVersion(
        val version: Int,
        val readsVersion: Int,
    ) : PackFault

    data object NoModels : PackFault

    data class ExtraNeedsUnlistedProp(
        val extraId: String,
    ) : PackFault

    /** An extra whose list of options does not hold together. */
    data class ExtraOptionsInvalid(
        val extraId: String,
    ) : PackFault

    data object BlankPermit : PackFault

    data object NoHookType : PackFault

    data object BlankInList : PackFault

    data class HookMissing(
        val type: String,
        val field: String,
    ) : PackFault

    /** Anything else, such as text that is not JSON, in the parser's own words. */
    data class Unreadable(
        val message: String?,
    ) : PackFault
}

internal class PackFormatException(
    val fault: PackFault,
) : IllegalArgumentException(fault.toString())

internal fun packRequire(
    condition: Boolean,
    fault: () -> PackFault,
) {
    if (!condition) throw PackFormatException(fault())
}

internal fun Throwable.packFault(): PackFault = (this as? PackFormatException)?.fault ?: PackFault.Unreadable(message)
