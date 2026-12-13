package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.data.shellQuote
import com.odininputmirror.domain.pack.EmulatorPack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One-time P2–P4 setup writers. Dolphin patches `Device=` under `[GCPad1]`…`[GCPad4]` with backup;
 * other emulators return guidance from the pack until a format is confirmed on-device.
 */
class EmulatorConfigWriters(private val shell: MirrorShell) {

    fun applyPlayerSetup(pack: EmulatorPack): EmulatorSetupResult {
        return when (pack.playerSetupWriter) {
            "dolphin_gcpad" -> writeDolphinGcpad(pack)
            else -> EmulatorSetupResult(
                success = false,
                message = pack.playerSetupNote
                    ?: "No automated writer for ${pack.displayName}; use force-stop hooks after pad swap.",
            )
        }
    }

    private fun writeDolphinGcpad(pack: EmulatorPack): EmulatorSetupResult {
        val path = pack.configPaths.firstOrNull()
            ?: return EmulatorSetupResult(false, "No config path in pack")
        val deviceNames = mapOf(
            1 to "Android/0/Retroid Pocket Controller",
            2 to "Android/1/Dock Pad 2",
            3 to "Android/2/Dock Pad 3",
            4 to "Android/3/Dock Pad 4",
        )
        val original = shell.read("cat ${path.shellQuote()}")
        if (original.isBlank()) {
            return EmulatorSetupResult(false, "Could not read $path — is Dolphin installed and configured?")
        }
        val backup = "$path.bak-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}"
        if (!shell.exec("cp ${path.shellQuote()} ${backup.shellQuote()}")) {
            return EmulatorSetupResult(false, "Could not back up $path")
        }
        val patched = patchDolphinGcpadIni(original, deviceNames)
        val staging = "$path.dockpadswap.tmp"
        if (!writeFileViaCat(staging, patched)) {
            return EmulatorSetupResult(false, "Could not stage patched ini")
        }
        val moved = shell.exec("mv ${staging.shellQuote()} ${path.shellQuote()}")
        return if (moved) {
            EmulatorSetupResult(true, "Updated GCPadNew.ini (backup at $backup)")
        } else {
            EmulatorSetupResult(false, "Could not replace $path")
        }
    }

    internal fun patchDolphinGcpadIni(
        content: String,
        deviceNames: Map<Int, String>,
    ): String {
        val lines = content.lines().toMutableList()
        var section: String? = null
        for (index in lines.indices) {
            val line = lines[index]
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line
                continue
            }
            if (section == null) continue
            val port = deviceNames.keys.firstOrNull { section.equals("[GCPad$it]", ignoreCase = true) } ?: continue
            val desired = deviceNames[port] ?: continue
            if (line.startsWith("Device=")) {
                lines[index] = "Device=$desired"
            }
        }
        return lines.joinToString("\n")
    }

    private fun writeFileViaCat(path: String, text: String): Boolean {
        // Chunk writes stay under typical ARG_MAX; config ini is small.
        shell.exec("rm -f ${path.shellQuote()}")
        return text.lineSequence().chunked(40).all { chunk ->
            val payload = chunk.joinToString("\n", postfix = "\n") { it.replace("'", "'\\''") }
            shell.exec("printf '%s' '$payload' >> ${path.shellQuote()}")
        }
    }
}

data class EmulatorSetupResult(
    val success: Boolean,
    val message: String,
)