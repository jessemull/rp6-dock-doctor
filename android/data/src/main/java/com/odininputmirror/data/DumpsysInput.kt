package com.odininputmirror.data

import com.odininputmirror.domain.model.FrameworkDevice

/**
 * The devices in `dumpsys input`'s Event Hub section. Each starts with a `N: name` line, and the
 * lines indented under it give its node, ids and key layout file:
 *
 * ```
 * Event Hub State:
 *   Devices:
 *     7: Retroid Pocket Controller
 *       Path: /dev/input/event7
 *       Descriptor: 4a5f0c
 *       Identifier: bus=0x0003, vendor=0x2022, product=0x3001, version=0x0000
 *       KeyLayoutFile: /system/usr/keylayout/Generic.kl
 * ```
 *
 * Only that section is read: later ones number other things the same way. A device with no path or
 * identifier is left out.
 */
internal fun parseDumpsysInput(text: String): List<FrameworkDevice> {
    val devices = mutableListOf<FrameworkDevice>()
    var name: String? = null
    var path: String? = null
    var vendor: Int? = null
    var product: Int? = null
    var keyLayout: String? = null
    var descriptor: String? = null
    var uniqueId: String? = null

    fun flush() {
        val n = name
        val p = path
        val v = vendor
        val pr = product
        if (n != null &&
            p != null &&
            v != null &&
            pr != null
        ) {
            devices += FrameworkDevice(p, n, v, pr, keyLayout, descriptor, uniqueId)
        }
        name = null
        path = null
        vendor = null
        product = null
        keyLayout = null
        descriptor = null
        uniqueId = null
    }

    val section =
        text
            .lineSequence()
            .dropWhile { it.trim() != "Event Hub State:" }
            .drop(1)
            .takeWhile { it.isBlank() || it.startsWith(" ") }
    for (line in section) {
        val trimmed = line.trim()
        val header = DEVICE_HEADER.matchEntire(line)
        when {
            header != null -> {
                flush()
                name = header.groupValues[1].trim()
            }
            name == null -> Unit
            trimmed.startsWith("Path:") -> path = trimmed.removePrefix("Path:").trim()
            trimmed.startsWith("Identifier:") -> {
                vendor = hexField(trimmed, "vendor")
                product = hexField(trimmed, "product")
            }
            trimmed.startsWith("Descriptor:") ->
                descriptor =
                    trimmed.removePrefix("Descriptor:").trim().ifEmpty { null }
            trimmed.startsWith("UniqueId:") ->
                uniqueId =
                    trimmed.removePrefix("UniqueId:").trim().ifEmpty { null }
            trimmed.startsWith("KeyLayoutFile:") ->
                keyLayout = trimmed.removePrefix("KeyLayoutFile:").trim().ifEmpty { null }
        }
    }
    flush()
    return devices
}

// Device headers sit four spaces in, under "  Devices:"; their fields six.
private val DEVICE_HEADER = Regex("""^ {4}-?\d+: (.+)$""")

private fun hexField(
    line: String,
    key: String,
): Int? =
    Regex("""\b$key=0x([0-9a-fA-F]+)""")
        .find(line)
        ?.groupValues
        ?.get(1)
        ?.toIntOrNull(16)
