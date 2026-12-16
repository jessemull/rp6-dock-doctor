package com.odininputmirror.data.pack

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Parses the shipped pack JSON under `android/app/src/main/assets/packs/` (not a stale copy).
 * Falls back to classpath resources when the assets tree is unreachable from the test cwd.
 */
class PackJsonTest {
    @Test
    fun shippedRp6DevicePackParses() {
        val pack = parseDevicePack(JSONObject(shippedPackText("packs/devices/rp6.json")))
        assertEquals("rp6", pack.id)
        assertEquals(0x2022, pack.vendorId)
        assertEquals(0x3001, pack.builtInProductId)
        assertTrue(pack.permittedSetprops.contains("persist.sys.retroid.gamepad_takeover"))
        assertTrue(pack.systemExtras.any { it.id == "gamepad_takeover" })
        assertTrue(pack.systemExtras.any { it.id == "tv_landscape" })
        assertTrue(pack.systemExtras.all { it.dockActions.isNotEmpty() })
        assertTrue(pack.dockHooks.any { it.type == "notify" })
        assertTrue(pack.undockHooks.any { it.type == "notify" })
    }

    @Test
    fun shippedEmulatorPacksParseAndRequirePackageNames() {
        val names = listOf("dolphin", "retroarch", "retroarch-aarch64", "ppsspp", "duckstation", "armsx2")
        val packs = names.map { name ->
            parseEmulatorPack(JSONObject(shippedPackText("packs/emulators/$name.json")))
        }
        assertEquals(names.toSet(), packs.map { it.id }.toSet())
        assertTrue(packs.all { it.packageName.isNotBlank() })
        assertTrue(packs.all { it.platforms.isNotBlank() })
        assertTrue(packs.all { it.restartOnDock })
        assertTrue(packs.all { it.restartOnUndock })
        assertTrue(packs.all { it.dockHooks.any { hook -> hook.type == "forceStop" } })
        assertTrue(packs.all { it.undockHooks.any { hook -> hook.type == "forceStop" } })
        assertEquals(
            "com.retroarch.aarch64",
            packs.single { it.id == "retroarch-aarch64" }.packageName,
        )
        assertEquals("PlayStation", packs.single { it.id == "duckstation" }.platforms)
        assertEquals("GameCube / Wii", packs.single { it.id == "dolphin" }.platforms)
    }

    @Test
    fun blankOrMissingPlatformsDefaultToMultiSystem() {
        val missing = parseEmulatorPack(
            JSONObject(
                """{"id":"x","displayName":"X","packageName":"com.example.x"}""",
            ),
        )
        val blank = parseEmulatorPack(
            JSONObject(
                """{"id":"y","displayName":"Y","packageName":"com.example.y","platforms":"  "}""",
            ),
        )
        assertEquals("Multi-system", missing.platforms)
        assertEquals("Multi-system", blank.platforms)
    }

    @Test
    fun malformedEmulatorPackIsRejected() {
        val thrown = runCatching {
            parseEmulatorPack(JSONObject("""{"id":"broken"}"""))
        }.exceptionOrNull()
        assertTrue(thrown != null)
    }

    @Test
    fun actionCatalogAllowlistIsNonEmpty() {
        val root = JSONObject(shippedPackText("packs/hooks/actions.json"))
        val allowed = root.getJSONArray("allowedActionTypes")
        assertTrue(allowed.length() >= 5)
    }

    private fun shippedPackText(path: String): String {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(8) {
            val current = dir ?: return@repeat
            for (prefix in listOf("android/app/src/main/assets", "app/src/main/assets")) {
                val file = File(current, "$prefix/$path")
                if (file.isFile) return file.readText()
            }
            dir = current.parentFile
        }
        return checkNotNull(javaClass.classLoader.getResourceAsStream(path)) { "missing $path" }
            .bufferedReader()
            .use { it.readText() }
    }
}
