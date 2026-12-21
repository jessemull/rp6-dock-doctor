package com.odininputmirror.data.pack

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertTrue(loader.problems().any { it.contains("\"Retroid Pocket 5\"") })
    }

    @Test
    fun everyShippedEmulatorPackLoads() {
        val names = File(resource("packs/emulators").toURI()).list().orEmpty().filter { it.endsWith(".json") }
        val packs = shippedLoader("Retroid Pocket 6").loadEmulatorPacks()

        assertEquals(names.map { it.removeSuffix(".json") }.toSet(), packs.map { it.id }.toSet())
        assertTrue(packs.all { it.packageName.isNotBlank() })
        assertTrue(packs.all { it.platforms.isNotBlank() })
        assertTrue(packs.all { it.restartOnDock })
        assertTrue(packs.all { it.restartOnUndock })
        assertTrue(packs.all { it.dockHooks.any { hook -> hook.type == "forceStop" } })
        assertTrue(packs.all { it.undockHooks.any { hook -> hook.type == "forceStop" } })
        assertEquals("com.retroarch.aarch64", packs.single { it.id == "retroarch-aarch64" }.packageName)
        assertEquals("PlayStation", packs.single { it.id == "duckstation" }.platforms)
        assertEquals("GameCube / Wii", packs.single { it.id == "dolphin" }.platforms)
        assertEquals(
            setOf("com.armsx2", "come.nanodata.armsx2"),
            packs.filter { it.id == "armsx2" }.map { it.packageName }.toSet(),
        )
        assertEquals("xyz.aethersx2.android", packs.single { it.id == "aethersx2" }.packageName)
    }

    @Test
    fun aPackNamingSeveralPackagesYieldsOneEntryPerPackage() {
        val packs =
            parseEmulatorPacks(
                JSONObject("""{"version":1,"id":"z","displayName":"Z","packageNames":["com.z.play","com.z"]}"""),
            )

        assertEquals(listOf("com.z.play", "com.z"), packs.map { it.packageName })
        assertTrue(packs.all { it.id == "z" && it.displayName == "Z" })
    }

    @Test
    fun everyShippedEmulatorPackageIsInTheManifestQueries() {
        val manifest = File("../app/src/main/AndroidManifest.xml").readText()
        val queried =
            Regex("""<package\s+android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        val packs = shippedLoader("Retroid Pocket 6").loadEmulatorPacks()

        val missing = packs.map { it.packageName }.filterNot { it in queried }
        assertTrue("Add these to <queries> in AndroidManifest.xml: $missing", missing.isEmpty())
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
                    "packs/emulators/new.json" to """{"version":2,"id":"new","packageName":"com.example.new"}""",
                    "packs/emulators/old.json" to """{"id":"old","packageName":"com.example.old"}""",
                    "packs/emulators/ok.json" to """{"version":1,"id":"ok","packageName":"com.example.ok"}""",
                ),
                model = "x",
            )

        assertEquals(listOf("ok"), loader.loadEmulatorPacks().map { it.id })
        assertTrue(loader.problems().any { it.contains("new.json") && it.contains("version 2") })
        assertTrue(loader.problems().any { it.contains("old.json") && it.contains("no version") })
    }

    @Test
    fun aMalformedHookRejectsThePackInsteadOfDroppingTheHook() {
        val loader =
            PackLoader(
                MapPackSource(
                    "packs/emulators/typeless.json" to
                        """{"version":1,"id":"t","packageName":"com.example.t","dockHooks":[{"package":"@package"}]}""",
                ),
                model = "x",
            )

        assertTrue(loader.loadEmulatorPacks().isEmpty())
        assertTrue(loader.problems().any { it.contains("typeless.json") })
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
        assertTrue(loader.problems().any { it.contains("d.json") && it.contains("permittedSetprops") })
    }

    @Test
    fun blankOrMissingPlatformsDefaultToMultiSystem() {
        val missing =
            parseEmulatorPacks(
                JSONObject("""{"version":1,"id":"x","packageName":"com.example.x"}"""),
            ).single()
        val blank =
            parseEmulatorPacks(
                JSONObject("""{"version":1,"id":"y","packageName":"com.example.y","platforms":"  "}"""),
            ).single()
        assertEquals("Multi-system", missing.platforms)
        assertEquals("Multi-system", blank.platforms)
    }

    @Test
    fun malformedEmulatorPackIsRejected() {
        val thrown = runCatching { parseEmulatorPacks(JSONObject("""{"version":1,"id":"broken"}""")) }.exceptionOrNull()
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
}
