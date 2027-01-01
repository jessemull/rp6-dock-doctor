package com.odininputmirror.data.fixtures

private val ECHO = Regex("""^echo '([^']*)'$""")

/** Runs each command of a `; ` batch through [one], for a fake shell that knows single commands. */
fun eachCommand(
    batch: String,
    one: (String) -> Unit,
) = batch.split("; ").forEach(one)

/** The output of a `; ` batch of reads, with [one] answering each and the marker lines echoed. */
fun answerEach(
    batch: String,
    one: (String) -> String,
): String =
    batch
        .split("; ")
        .map { part -> ECHO.find(part)?.groupValues?.get(1) ?: one(part) }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
