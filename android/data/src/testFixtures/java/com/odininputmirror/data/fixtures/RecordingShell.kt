package com.odininputmirror.data.fixtures

import com.odininputmirror.data.MirrorShell
import java.io.File

/**
 * Available [MirrorShell] that records what it is asked to run. [readResult] answers every read;
 * a command [refuse] matches, or every command while [deliver] is false, reports not delivered.
 */
class RecordingShell(
    var readResult: (String) -> String = { "" },
) : MirrorShell {
    var deliver = true
    var available = true
    var refuse: (String) -> Boolean = { false }

    /** Stands in for what a command does on the handheld. */
    var onExec: (String) -> Unit = {}
    val executed = mutableListOf<String>()
    val reads = mutableListOf<String>()
    val launchedDaemons = mutableListOf<String>()

    /** Every exec and read, in order. */
    val commands = mutableListOf<String>()

    override val isAvailable: Boolean
        get() = available

    override fun exec(command: String): Boolean {
        executed += command
        commands += command
        onExec(command)
        return deliver && !refuse(command)
    }

    override fun read(command: String): String {
        reads += command
        commands += command
        return readResult(command)
    }

    override fun launchDaemon(
        command: String,
        binary: File,
    ): Boolean {
        launchedDaemons += command
        return deliver
    }
}
