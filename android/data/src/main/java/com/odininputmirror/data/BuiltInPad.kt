package com.odininputmirror.data

import com.odininputmirror.data.AndroidInputDeviceRepository.ProcInputEntry
import com.odininputmirror.domain.model.TargetTraits

/** What the built-in pad can receive. Taken from every listing, since every setup screen asks for it. */
internal class BuiltInPad(
    private val keyLayouts: KeyLayoutFiles,
    private val rearKeys: Boolean,
) {
    private class Reading(
        val entry: ProcInputEntry,
        val traits: TargetTraits,
    )

    @Volatile
    private var reading: Reading? = null

    val traits: TargetTraits? get() = reading?.traits

    /** [entry] is the pad as just listed, or null when it was not there. */
    fun note(entry: ProcInputEntry?) {
        if (entry != null && entry == reading?.entry) return
        reading = entry?.takeIf { it.keyBits.isNotEmpty() || it.absBits.isNotEmpty() }?.let(::read)
    }

    fun forget() {
        reading = null
    }

    private fun read(entry: ProcInputEntry): Reading {
        val layout = keyLayouts.resolve(entry.vendorId, entry.productId)
        return Reading(
            entry,
            TargetTraits(
                keys = entry.keyBits,
                axes = entry.absBits,
                keyLabels = layout.keyLabels,
                axisLabels = layout.axisLabels,
                rearKeys = rearKeys,
            ),
        )
    }
}
