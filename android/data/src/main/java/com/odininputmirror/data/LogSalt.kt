package com.odininputmirror.data

import android.content.Context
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
    private val random by lazy { SecureRandom() }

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
