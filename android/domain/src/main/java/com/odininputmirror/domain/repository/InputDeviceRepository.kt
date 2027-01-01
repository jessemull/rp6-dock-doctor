package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.FrameworkDevice
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.ControllerIdentity
import com.odininputmirror.domain.profile.Layout

interface InputDeviceRepository {
    fun getConnectedControllers(): List<ControllerDevice>

    /**
     * What the mirror's target — the internal pad — declares it can receive, read from the live
     * device. Null when there is no internal pad to inspect. A profile push then forwards untouched
     * (an empty binding table); the editor and the test view report that the built-in pad could
     * not be read.
     */
    fun targetTraits(): TargetTraits? = null

    /** What the Dock Pads of Players 2–4 declare, with M1 and M2 where this handheld has them. */
    fun dockPadTraits(): TargetTraits = DOCK_PAD_TRAITS

    /**
     * The capability bitmasks of the REAL external controller behind this mapping key. Same shape as
     * the target's traits, no labels: what matters here is which codes the pad declares, because the
     * controller database's indices only mean anything counted over exactly that set.
     */
    fun sourceTraits(key: MappingKey): TargetTraits? = null

    /**
     * Whether this handheld's firmware republishes a pad with the pad's own codes, untranslated. A
     * twin then needs the real pad's database entry like the real pad would; otherwise the firmware
     * has already put it in the built-in pad's layout.
     */
    fun twinPassesCodesThrough(): Boolean = false

    /** Bus, ids, version and name of the REAL controller behind this key, for database matching. */
    fun identity(key: MappingKey): ControllerIdentity? = null

    /** The capability sets of the node at [path] — the one the daemon reads — or null if unreadable. */
    fun readNodeLayout(path: String): Layout? = null

    /**
     * Answers every question [block] asks from one read of each device list: the kernel's and, when a
     * question needs it, Android's. Each read is a slow privileged command, so anything asking several
     * questions about the same moment belongs in one. [block] must stay on its thread.
     */
    fun <T> inOneRead(block: () -> T): T = block()

    /**
     * [inOneRead] without a command when nothing has changed since the last one: the lists are read
     * again only after a controller came or went, or the mirror started or stopped. For everything that
     * asks often, or only to show; what a user is about to rely on, like setup, reads afresh.
     */
    fun <T> inKnownRead(block: () -> T): T = inOneRead(block)

    /** A controller changed in a way that cannot be seen for free, so nothing read before is right. */
    fun controllersChanged() = Unit

    /** How Android lists the node at [path], key layout file included; null when it does not list it. */
    fun frameworkDevice(path: String): FrameworkDevice? = null

    /** Every node Android lists, in one read, for asking about several. */
    fun frameworkDevices(): List<FrameworkDevice> = emptyList()
}
