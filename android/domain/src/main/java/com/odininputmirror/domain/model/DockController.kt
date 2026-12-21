package com.odininputmirror.domain.model

/** What plays while docked: the user's own controller, forwarded, or the Retroid's buttons. */
enum class DockController {
    External,
    BuiltIn,
    ;

    val other: DockController get() = if (this == External) BuiltIn else External

    companion object {
        fun fromStorage(value: String?): DockController = values().firstOrNull { it.name == value } ?: External
    }
}
