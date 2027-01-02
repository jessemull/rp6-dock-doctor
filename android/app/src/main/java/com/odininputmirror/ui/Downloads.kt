package com.odininputmirror.ui

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import com.odininputmirror.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Under Downloads: where a file manager or a PC over USB finds what the app saves, and an uninstall leaves it. */
internal const val DOWNLOAD_FOLDER = "Rp6DockDoctor"

/** When a file was saved, in its name. */
internal const val DOWNLOAD_STAMP = "yyyyMMdd-HHmmss"

internal fun downloadName(
    what: String,
    type: String,
) = "rp6-dock-doctor-$what-${SimpleDateFormat(DOWNLOAD_STAMP, Locale.US).format(Date())}.$type"

/** Saves [text] as [name] in [DOWNLOAD_FOLDER], leaving no half-made file when it cannot. */
internal fun writeDownload(
    context: Context,
    name: String,
    mimeType: String,
    text: () -> String,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        throw UserFacingException(context.getString(R.string.settings_result_saving_to_downloads_needs_android))
    }
    val content = text()
    val resolver = context.contentResolver
    val uri =
        resolver
            .createDownload(name, mimeType)
            .orRefused(context, R.string.settings_result_android_refused_to_create_the)
    val saved =
        runCatching {
            val output =
                resolver
                    .openOutputStream(uri)
                    .orRefused(context, R.string.settings_result_android_refused_to_open_the)
            output.use { it.write(content.toByteArray()) }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }
    saved.exceptionOrNull()?.let { resolver.delete(uri, null, null) }
    saved.getOrThrow()
}

private fun <T : Any> T?.orRefused(
    context: Context,
    @StringRes why: Int,
): T = this ?: throw UserFacingException(context.getString(why))

@RequiresApi(Build.VERSION_CODES.Q)
private fun ContentResolver.createDownload(
    name: String,
    mimeType: String,
): Uri? =
    insert(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        },
    )
