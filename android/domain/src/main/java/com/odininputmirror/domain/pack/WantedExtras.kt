package com.odininputmirror.domain.pack

import com.odininputmirror.domain.model.MirrorSettings

/**
 * What [settings] ask of a docked handheld: each extra to apply, by id and in pack order, with the
 * actions that apply it. An extra set to match the handheld, or to an option this build does not
 * have or does not offer now, is not in it.
 */
fun DevicePack.wantedExtras(settings: MirrorSettings): Map<String, List<HookAction>> {
    if (!settings.systemExtrasEnabled) return emptyMap()
    return buildMap {
        systemExtras.forEach { extra ->
            if (extra.options.isEmpty()) {
                if (extra.id in settings.enabledSystemExtraIds) put(extra.id, extra.dockActions)
            } else {
                val option = extra.options.firstOrNull { it.id == settings.systemExtraChoices[extra.id] }
                if (option != null && option.isOffered(settings.systemExtraChoices)) {
                    put(extra.id, option.actionsWith(settings.systemExtraNumbers[extra.id]))
                }
            }
        }
    }
}

private fun ExtraOption.actionsWith(saved: Int?): List<HookAction> {
    val range = number ?: return dockActions
    val value = (saved ?: range.default).coerceIn(range.min, range.max).toString()
    return dockActions.map { if (it.value == ExtraOption.NUMBER_VALUE) it.copy(value = value) else it }
}
