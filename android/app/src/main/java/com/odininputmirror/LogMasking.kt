package com.odininputmirror

import java.security.MessageDigest

// The same token the diagnostics report puts in place of an address or serial, so one controller
// reads the same in both and two controllers never share a token.
private val UNIQ_ID = Regex("uniq/([^,\\s)\\]}#]+)")

internal fun maskUniqIds(text: String): String =
    UNIQ_ID.replace(text) { match -> "uniq/#${shortHash(match.groupValues[1])}" }

private fun shortHash(value: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(value.trim().lowercase().toByteArray())
        .take(4)
        .joinToString("") { "%02x".format(it) }
