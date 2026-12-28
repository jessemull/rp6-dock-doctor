package com.odininputmirror.data.pack

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream

/** Loads the packs the app ships (`app/src/main/assets/packs/`, on the test classpath). */
class PackJsonTest {
    @Test
    fun shippedRp6DevicePackIsSelectedByModel() {
        val pack = checkNotNull(shippedLoader("Retroid Pocket 6").loadDevicePack())

        assertEquals("rp6", pack.id)
        assertEquals(setOf("Retroid Pocket 6"), pack.models)
        assertTrue(pack.permittedSetprops.contains("persist.sys.retroid.gamepad_takeover"))
        assertTrue(pack.systemExtras.any { it.id == "gamepad_takeover" })
        assertTrue(pack.systemExtras.any { it.id == "tv_landscape" })
        assertTrue(pack.systemExtras.all { it.dockActions.isNotEmpty() })
        assertEquals(
            "persist.vendor.fan.mode",
            pack.systemExtras.single { it.id == "fan_performance" }.requiresPresentProp,
        )
        assertTrue(pack.dockHooks.any { it.type == "notify" })
        assertTrue(pack.undockHooks.any { it.type == "notify" })
    }

    @Test
    fun modelMatchIgnoresCaseAndSurroundingSpace() {
        assertNotNull(shippedLoader(" retroid pocket 6 ").loadDevicePack())
    }

    @Test
    fun anUnknownModelGetsNoDevicePackAndSaysSo() {
        val loader = shippedLoader("Retroid Pocket 5")

        assertNull(loader.loadDevicePack())
        assertTrue(PackIssue.NoDevicePack("Retroid Pocket 5") in loader.problems())
    }

    @Test
    fun shippedActionCatalogNoLongerOffersMirrorStart() {
        val catalog = shippedLoader("Retroid Pocket 6").loadActionCatalog()

        assertTrue(catalog.allowedTypes.containsAll(setOf("notify", "forceStop", "setprop", "settings")))
        assertFalse("mirror.start" in catalog.allowedTypes)
    }

    @Test
    fun aPackOfAnotherVersionIsRejectedAndReported() {
        val loader =
            PackLoader(
                MapPackSource(
                    "packs/devices/new.json" to """{"version":2,"id":"new","models":["x"]}""",
                    "packs/devices/old.json" to """{"id":"old","models":["x"]}""",
                    "packs/devices/ok.json" to """{"version":1,"id":"ok","models":["x"]}""",
                ),
                model = "x",
            )

        assertEquals("ok", loader.loadDevicePack()?.id)
        assertTrue(rejected("new.json", PackFault.WrongVersion(2, PACK_VERSION)) in loader.problems())
        assertTrue(rejected("old.json", PackFault.NoVersion(PACK_VERSION)) in loader.problems())
    }

    @Test
    fun aMalformedHookRejectsThePackInsteadOfDroppingTheHook() {
        val loader =
            PackLoader(
                MapPackSource(
                    "packs/devices/typeless.json" to
                        """{"version":1,"id":"t","models":["x"],"dockHooks":[{"package":"com.example.t"}]}""",
                ),
                model = "x",
            )

        assertNull(loader.loadDevicePack())
        assertTrue(rejected("typeless.json", PackFault.NoHookType) in loader.problems())
    }

    @Test
    fun anExtraRequiringAnUnlistedPropertyRejectsThePack() {
        val loader =
            PackLoader(
                MapPackSource(
                    "packs/devices/d.json" to
                        """{"version":1,"id":"d","models":["x"],"permittedSetprops":["a.b"],
                        "systemExtras":[{"id":"e","requiresPresentProp":"ro.secret",
                        "dockActions":[{"type":"setprop","key":"a.b","value":"1"}]}]}""",
                ),
                model = "x",
            )

        assertNull(loader.loadDevicePack())
        assertTrue(rejected("d.json", PackFault.ExtraNeedsUnlistedProp("e")) in loader.problems())
    }

    @Test
    fun malformedDevicePackIsRejected() {
        val thrown = runCatching { parseDevicePack(JSONObject("""{"version":1,"id":"broken"}""")) }.exceptionOrNull()
        assertTrue(thrown != null)
    }

    private fun resource(path: String) = checkNotNull(javaClass.classLoader.getResource(path)) { "missing $path" }

    private fun shippedLoader(model: String) =
        PackLoader(
            object : PackSource {
                override fun list(dir: String): List<String> = File(resource(dir).toURI()).list().orEmpty().toList()

                override fun open(path: String): InputStream = resource(path).openStream()
            },
            model,
        )

    private class MapPackSource(
        vararg files: Pair<String, String>,
    ) : PackSource {
        private val files = files.toMap()

        override fun list(dir: String): List<String> =
            files.keys.filter { it.substringBeforeLast('/') == dir }.map { it.substringAfterLast('/') }

        override fun open(path: String): InputStream = files.getValue(path).byteInputStream()
    }

    @Test
    fun aHookMissingWhatItActsOnRejectsThePack() {
        val incomplete =
            listOf(
                """{"type":"setprop","key":"k"}""",
                """{"type":"settings","key":"k","value":"1"}""",
                """{"type":"forceStop"}""",
                """{"type":"notify"}""",
            )
        for (hook in incomplete) {
            val pack = """{"version":1,"id":"x","models":["X"],"dockHooks":[$hook]}"""
            assertThrows(hook, IllegalArgumentException::class.java) { parseDevicePack(JSONObject(pack)) }
        }
    }

    @Test
    fun aNoticeInTheOlderFormWithItsOwnWordsStillLoads() {
        val pack =
            """{"version":1,"id":"x","models":["X"],
            "dockHooks":[{"type":"notify","title":"Title","text":"Text"}]}"""
        val notice = parseDevicePack(JSONObject(pack)).dockHooks.single()

        assertEquals("Title" to "Text", notice.title to notice.text)
        assertNull(notice.textKey)
    }

    @Test
    fun aNoticeMayBeTitledByKeyAlone() {
        val pack =
            """{"version":1,"id":"x","models":["X"],
            "dockHooks":[{"type":"notify","titleKey":"product_name","textKey":"display_connected"}]}"""
        val notice = parseDevicePack(JSONObject(pack)).dockHooks.single()

        assertEquals("product_name" to "display_connected", notice.titleKey to notice.textKey)
    }

    private fun rejected(
        name: String,
        fault: PackFault,
    ) = PackIssue.Rejected("packs/devices/$name", fault)

    @Test
    fun anEmptyValueIsKept() {
        val pack = """{"version":1,"id":"x","models":["X"],"dockHooks":[{"type":"setprop","key":"k","value":""}]}"""

        assertEquals("", parseDevicePack(JSONObject(pack)).dockHooks.single().value)
    }
}
