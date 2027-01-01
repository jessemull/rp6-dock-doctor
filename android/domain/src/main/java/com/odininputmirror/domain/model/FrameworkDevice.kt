package com.odininputmirror.domain.model

/** One input device Android lists, with the node it is read from. */
data class FrameworkDevice(
    val path: String,
    val name: String,
    val vendorId: Int,
    val productId: Int,
    /** The key layout file Android reads the device's codes through; null when it names none. */
    val keyLayoutFile: String?,
    /** Android's own id for it, the same as `InputDevice.getDescriptor()`; null when not listed. */
    val descriptor: String? = null,
    /** Bluetooth MAC or USB serial; null when the node reports none. */
    val uniqueId: String? = null,
) {
    /** Android reads it through the stock gamepad table, so its codes can be read back the same way. */
    val usesGenericLayout: Boolean get() = keyLayoutFile?.substringAfterLast('/') == "Generic.kl"
}
