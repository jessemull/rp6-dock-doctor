package com.odininputmirror.ui

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import com.odininputmirror.data.AppLog

/** The Emulators tab's app icons, kept so opening it again shows them at once. */
internal object AppIcons {
    private const val KEPT = 64
    private val icons = LruCache<String, ImageBitmap>(KEPT)

    fun kept(packageName: String): ImageBitmap? = icons.get(packageName)

    /** BLOCKS while [load] draws the icon. One that failed is tried again the next time. */
    fun read(
        packageName: String,
        load: () -> ImageBitmap,
    ): ImageBitmap? =
        kept(packageName)
            ?: runCatching(load)
                // Neither the package nor the message, which holds it: a shared report must not name apps.
                .onFailure { AppLog.i("AppIcons", "No icon for a listed app: ${it.javaClass.simpleName}") }
                .getOrNull()
                ?.also { icons.put(packageName, it) }

    /** An app may have been updated, and its icon changed. */
    fun forget() = icons.evictAll()
}
