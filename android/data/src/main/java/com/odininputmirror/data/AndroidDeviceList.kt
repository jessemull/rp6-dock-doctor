package com.odininputmirror.data

import android.view.InputDevice
import com.odininputmirror.data.AndroidInputDeviceRepository.ProcInputEntry
import com.odininputmirror.domain.model.FrameworkDevice
import java.security.MessageDigest
import java.util.Locale

/** One input device as Android tells any app of it, which leaves out the node it is read from. */
internal data class AndroidInput(
    val id: Int,
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val descriptor: String,
)

internal fun androidInputs(): List<AndroidInput> =
    InputDevice
        .getDeviceIds()
        .toList()
        .mapNotNull(InputDevice::getDevice)
        .map { AndroidInput(it.id, it.name.orEmpty(), it.vendorId, it.productId, it.descriptor.orEmpty()) }

/**
 * Which of the kernel's [nodes] each device in [listed] is. A node Android does not list is left out.
 *
 * `dumpsys input` says this outright, and must never be run: it asks every controller for its battery
 * while holding the lock all input waits on, so one that does not answer freezes every button and the
 * touchscreen for seconds.
 *
 * A node with a unique string has a descriptor that can be worked out. One without is numbered by
 * Android in the order it was found, so those of one model and name are paired oldest first. Devices
 * that were connected before Android started may be found in another order, which can only mix up two
 * controllers that nothing tells apart.
 */
internal fun androidDeviceList(
    nodes: List<ProcInputEntry>,
    listed: List<AndroidInput>,
    keyLayoutFile: (ProcInputEntry) -> String?,
): List<FrameworkDevice> {
    val byDescriptor = listed.associateBy { it.descriptor }
    val known =
        nodes
            .filter { it.uniq.isNotEmpty() }
            .mapNotNull { node -> byDescriptor[descriptorOf(node)]?.let { node to it } }
            .toMap()
    val taken = known.values.toSet()
    val unclaimed =
        listed
            .filter { it !in taken }
            .sortedBy { it.id }
            .groupBy { Triple(it.vendorId, it.productId, it.name) }
    val paired =
        nodes
            .filter { it !in known }
            .sortedBy { it.inputNumber }
            .groupBy { Triple(it.vendorId, it.productId, it.name) }
            .flatMap { (model, same) -> same.zip(unclaimed[model].orEmpty()) }
            .toMap()
    return nodes.mapNotNull { node ->
        val input = known[node] ?: paired[node] ?: return@mapNotNull null
        FrameworkDevice(
            path = node.path,
            name = node.name,
            vendorId = node.vendorId,
            productId = node.productId,
            keyLayoutFile = keyLayoutFile(node),
            descriptor = input.descriptor,
            uniqueId = node.uniq.ifEmpty { null },
        )
    }
}

/** `InputDevice.getDescriptor()` of a node with a unique string, as Android's EventHub makes it. */
internal fun descriptorOf(node: ProcInputEntry): String {
    val raw = String.format(Locale.ROOT, ":%04x:%04x:uniqueId:%s", node.vendorId, node.productId, node.uniq)
    // Android's own choice, so it must match. It only names a controller: never use it to protect anything.
    // codeql[java/potentially-weak-cryptographic-algorithm]: not used for security.
    val hash = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
    return hash.joinToString("") { "%02x".format(Locale.ROOT, it) }
}
