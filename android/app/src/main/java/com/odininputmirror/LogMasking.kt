package com.odininputmirror

import com.odininputmirror.data.LogSalt
import java.security.MessageDigest

// The same token the diagnostics report puts in place of an address or serial, so one controller
// reads the same in both and two controllers never share a token.
// A USB serial may hold spaces, so the value runs to a separator, the next `name=`, or the line's end.
private val UNIQ_ID =
    Regex(
        "uniq/((?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}|[^,\\n\\r)\\]}#\"]+?(?=[ \\t]+(?:[A-Za-z]+=|uniq/|->|\\()|[ \\t]*(?:[,\\n\\r)\\]}#\"]|$)))",
    )

internal fun maskUniqIds(text: String): String =
    UNIQ_ID.replace(text) { match -> "uniq/#${shortHash(match.groupValues[1])}" }

private fun shortHash(value: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest((LogSalt.value + value.trim().lowercase()).toByteArray())
        .take(4)
        .joinToString("") { "%02x".format(it) }
