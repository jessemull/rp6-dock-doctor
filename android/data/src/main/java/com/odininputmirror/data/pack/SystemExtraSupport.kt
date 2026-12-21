package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.pack.SystemExtraPack
import java.util.concurrent.ConcurrentHashMap

/**
 * Whether this firmware has the property an extra needs ([SystemExtraPack.requiresPresentProp]).
 * Answers are kept for the life of the process. A failed privileged read counts as supported and
 * is asked again next time, so a busy PServer never hides an extra.
 */
class SystemExtraSupport internal constructor(
    private val privileged: PrivilegedHookShell,
) {
    constructor(shell: MirrorShell) : this(PrivilegedHookShell(shell))

    private val present = ConcurrentHashMap<String, Boolean>()

    fun isSupported(extra: SystemExtraPack): Boolean {
        val prop = extra.requiresPresentProp ?: return true
        present[prop]?.let { return it }
        return when (privileged.readSetprop(prop)) {
            is SetpropRead.Value -> true.also { present[prop] = true }
            SetpropRead.Unset -> false.also { present[prop] = false }
            SetpropRead.Failed -> true
        }
    }

    fun supported(extras: List<SystemExtraPack>): List<SystemExtraPack> = extras.filter(::isSupported)
}
