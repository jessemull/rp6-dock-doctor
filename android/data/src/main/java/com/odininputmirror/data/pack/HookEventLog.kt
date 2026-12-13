package com.odininputmirror.data.pack

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Ring buffer of recent hook executions for the status UI and diagnostics export. */
object HookEventLog {
    private const val MAX = 50
    private val lock = Any()
    private val entries = ArrayDeque<String>(MAX)

    fun record(line: String) {
        val stamped = "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())} $line"
        synchronized(lock) {
            while (entries.size >= MAX) entries.removeFirst()
            entries.addLast(stamped)
        }
    }

    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) { entries.clear() }
}