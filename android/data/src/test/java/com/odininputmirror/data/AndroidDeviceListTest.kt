package com.odininputmirror.data

import com.odininputmirror.data.AndroidInputDeviceRepository.ProcInputEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidDeviceListTest {
    private val builtIn = node(7, "Retroid Pocket Controller", 0x2022, 0x3001)
    private val mouse = node(8, "Retroid Pocket Virtual Mouse", 0x2022, 0x3001)
    private val twin = node(10, "Xbox Wireless Controller", 0x2022, 0x3001)
    private val second = node(11, "Xbox Wireless Controller", 0x045e, 0x02e0, "aa:bb:cc:00:00:01")

    private fun descriptors(
        nodes: List<ProcInputEntry>,
        listed: List<AndroidInput>,
    ) = androidDeviceList(nodes, listed) { null }.associate { it.path to it.descriptor }

    @Test
    fun theDescriptorIsTheOneAndroidMakes() {
        // printf ':045e:02e0:uniqueId:aa:bb:cc:00:00:01' | shasum
        assertEquals("9f9512595936b1bace054bbd40cb575e55342724", descriptorOf(second))
    }

    @Test
    fun theBuiltInPadATwinAndASecondControllerAreToldApart() {
        val listed =
            listOf(
                input(12, second, descriptorOf(second)),
                input(11, twin, "twin"),
                input(9, mouse, "mouse"),
                input(8, builtIn, "built-in"),
            )

        assertEquals(
            mapOf(
                builtIn.path to "built-in",
                mouse.path to "mouse",
                twin.path to "twin",
                second.path to descriptorOf(second),
            ),
            descriptors(listOf(builtIn, mouse, twin, second), listed),
        )
    }

    @Test
    fun twoOfOneModelWithNoUniqueStringArePairedOldestFirst() {
        val older = node(12, "Wired Pad", 0x045e, 0x028e, inputNumber = 30)
        val newer = node(9, "Wired Pad", 0x045e, 0x028e, inputNumber = 31)
        val listed = listOf(input(6, newer, "later"), input(5, older, "first"))

        assertEquals(mapOf(older.path to "first", newer.path to "later"), descriptors(listOf(newer, older), listed))
    }

    @Test
    fun twoOfOneModelWithUniqueStringsAreNeverMixedUp() {
        val other = second.copy(path = "/dev/input/event12", uniq = "aa:bb:cc:00:00:02", inputNumber = 1)
        val listed = listOf(input(5, second, descriptorOf(second)), input(6, other, descriptorOf(other)))

        assertEquals(
            mapOf(second.path to descriptorOf(second), other.path to descriptorOf(other)),
            descriptors(listOf(second, other), listed),
        )
        // One Android has not listed yet takes nobody else's place.
        assertEquals(
            mapOf(second.path to descriptorOf(second)),
            descriptors(listOf(second, other), listed.take(1)),
        )
    }

    @Test
    fun theNodesOfOneControllerShareItsDescriptor() {
        val touchpad = second.copy(path = "/dev/input/event12", name = "Xbox Wireless Controller Touchpad")

        assertEquals(
            setOf(second.path, touchpad.path),
            descriptors(listOf(second, touchpad), listOf(input(5, second, descriptorOf(second)))).keys,
        )
    }

    @Test
    fun aNodeAndroidDoesNotListIsLeftOut() {
        assertEquals(emptyMap<String, String>(), descriptors(listOf(twin), listOf(input(8, builtIn, "built-in"))))
    }

    @Test
    fun theKeyLayoutFileIsTheFirstAndroidWouldFind() {
        val files =
            mutableSetOf("/system/usr/keylayout/Generic.kl")
        val layouts = KeyLayoutFiles { path -> "".takeIf { path in files } }
        val pad = second.copy(version = 0x0903)

        fun listed() =
            androidDeviceList(listOf(pad), listOf(input(5, pad, descriptorOf(pad))), layouts::fileFor).single()

        assertTrue(listed().usesGenericLayout)
        for (file in listOf(
            "/system/usr/keylayout/Xbox_Wireless_Controller.kl",
            "/system/usr/keylayout/Vendor_045e_Product_02e0.kl",
            "/vendor/usr/keylayout/Vendor_045e_Product_02e0.kl",
            "/system/usr/keylayout/Vendor_045e_Product_02e0_Version_0903.kl",
        )) {
            files += file
            assertEquals(file, listed().keyLayoutFile)
            assertFalse(listed().usesGenericLayout)
        }
    }

    private fun input(
        id: Int,
        node: ProcInputEntry,
        descriptor: String,
    ) = AndroidInput(id, node.name, node.vendorId, node.productId, descriptor)

    private fun node(
        number: Int,
        name: String,
        vendor: Int,
        product: Int,
        uniq: String = "",
        inputNumber: Int = number,
    ) = ProcInputEntry(
        name = name,
        handlers = listOf("event$number"),
        path = "/dev/input/event$number",
        eventName = "event$number",
        bus = 5,
        vendorId = vendor,
        productId = product,
        uniq = uniq,
        inputNumber = inputNumber,
    )
}
