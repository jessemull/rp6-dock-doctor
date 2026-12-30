package com.odininputmirror.data

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * A random value of this install, mixed into the short hashes that stand for addresses and serials in
 * logs and reports, so a shared report cannot be matched against guessed addresses. One controller
 * still reads the same on every line of one install.
 */
object LogSalt {
    private const val PREFS = "log_salt"
    private const val KEY = "salt"
    private const val BYTES = 16
    private const val HASH_BYTES = 4
    private val random by lazy { SecureRandom() }

    /** A Bluetooth address anywhere in a line. */
    val ADDRESS = Regex("(?i)\\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b")

    /** The token that stands for an address or serial, however it was cased or padded. */
    fun shortHash(raw: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest((value + raw.trim().lowercase()).toByteArray())
            .take(HASH_BYTES)
            .joinToString("") { "%02x".format(it) }

    @Volatile
    var value: String = ""
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        value = prefs.getString(KEY, null)
            ?: ByteArray(BYTES)
                .also { random.nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
                .also { prefs.edit().putString(KEY, it).apply() }
    }
}
