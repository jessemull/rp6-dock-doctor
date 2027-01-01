package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.DockedValue
import com.odininputmirror.domain.pack.ExtraNumber
import com.odininputmirror.domain.pack.OptionRequirement
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.protocol.RestorePlan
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
        assertTrue(pack.systemExtras.all { it.dockActions.isNotEmpty() != it.options.isNotEmpty() })
        // The firmware sets the fan when performance changes, so the fan has to come after it.
        val ids = pack.systemExtras.map { it.id }
        assertTrue(ids.indexOf("performance") < ids.indexOf("fan"))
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
    fun everySettingTheShippedPackWritesIsPermittedAndFitsTheRestorePlan() {
        val pack = checkNotNull(shippedLoader("Retroid Pocket 6").loadDevicePack())
        val changes = pack.systemExtras.flatMap { it.changes }.distinctBy { it.target }

        changes.filter { it.type == "settings" }.forEach {
            assertTrue(it.target, SettingsPermit(it.namespace!!, it.key!!) in pack.permittedSettings)
        }
        changes.filter { it.type == "setprop" }.forEach { assertTrue(it.target, it.key in pack.permittedSetprops) }
        assertTrue(changes.size <= RestorePlan.MAX_ENTRIES)
    }

    @Test
    fun anExtraWithAListOfOptionsIsRead() {
        val extra =
            parseDevicePack(
                packWithExtras(
                    """{"id":"mode","options":[$LOW],"firmwareRewrites":[
                    {"type":"settings","namespace":"system","key":"fan",
                    "docked":{"insteadOf":"0","value":"4","exceptOptions":["low"]}}]}""",
                    """{"id":"fan","options":[{"id":"set","label":"Set","number":{"min":0,"max":9,"default":4},
                    "requires":{"extra":"mode","options":["low"]},
                    "dockActions":[{"type":"settings","namespace":"system","key":"fan","value":"@number"}]}]}""",
                ),
            ).systemExtras

        assertEquals("low", extra[0].options.single().label)
        assertEquals(
            "settings:system:fan",
            extra[0]
                .firmwareRewrites
                .single()
                .action.target,
        )
        assertEquals(DockedValue("0", "4", setOf("low")), extra[0].firmwareRewrites.single().docked)
        val set = extra[1].options.single()
        assertEquals(ExtraNumber(0, 9, 4), set.number)
        assertEquals(OptionRequirement("mode", setOf("low")), set.requires)
    }

    @Test
    fun optionsThatDoNotHoldTogetherRejectThePack() {
        val write = """{"type":"setprop","key":"k","value":"1"}"""
        val numbered = """{"type":"setprop","key":"k","value":"@number"}"""
        val bad =
            listOf(
                """{"id":"e","dockActions":[$write],"options":[$LOW]}""",
                """{"id":"e","options":[$LOW,$LOW]}""",
                """{"id":"e","options":[{"id":"a","dockActions":[]}]}""",
                """{"id":"e","options":[{"id":"a","dockActions":[$numbered]}]}""",
                """{"id":"e","options":[{"id":"a","number":{"min":0,"max":9,"default":4},"dockActions":[$write]}]}""",
                """{"id":"e","options":[{"id":"a","number":{"min":5,"max":9,"default":4},"dockActions":[$numbered]}]}""",
                """{"id":"e","options":[{"id":"a","number":{"min":0,"max":3,"default":4},"dockActions":[$numbered]}]}""",
                """{"id":"e","options":[{"id":"a","requires":{"extra":"x","options":["y"]},"dockActions":[$write]}]}""",
                """{"id":"e","options":[$LOW,{"id":"a","requires":{"extra":"e","options":[]},"dockActions":[$write]}]}""",
            )
        for (extra in bad) {
            val thrown = assertThrows(extra, PackFormatException::class.java) { parseDevicePack(packWithExtras(extra)) }
            assertEquals(PackFault.ExtraOptionsInvalid("e"), thrown.fault)
        }
    }

    private fun packWithExtras(vararg extras: String) =
        JSONObject("""{"version":1,"id":"d","models":["x"],"systemExtras":[${extras.joinToString()}]}""")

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

    private companion object {
        const val LOW = """{"id":"low","dockActions":[{"type":"setprop","key":"k","value":"1"}]}"""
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
