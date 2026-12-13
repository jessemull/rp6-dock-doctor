package com.odininputmirror.data.pack

import android.content.Context
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.EmulatorPack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack
import org.json.JSONArray
import org.json.JSONObject

/**
 * Loads JSON packs shipped under `assets/packs/`. Emulator lists are not hardcoded in Kotlin —
 * call [loadEmulatorPacks] and intersect with installed packages at the call site.
 */
class PackLoader(context: Context) {
    private val assets = context.applicationContext.assets

    fun loadActionCatalog(): HookActionCatalog {
        val root = readJsonObject("packs/hooks/actions.json")
        val allowed = root.getJSONArray("allowedActionTypes").toStringSet()
        return HookActionCatalog(
            version = root.optInt("version", 1),
            allowedTypes = allowed,
        )
    }

    fun loadDevicePack(deviceId: String = "rp6"): DevicePack? =
        runCatching { parseDevicePack(readJsonObject("packs/devices/$deviceId.json")) }
            .getOrNull()

    fun loadEmulatorPacks(): List<EmulatorPack> {
        val names = assets.list("packs/emulators").orEmpty().filter { it.endsWith(".json") }
        return names.mapNotNull { name ->
            runCatching { parseEmulatorPack(readJsonObject("packs/emulators/$name")) }.getOrNull()
        }
    }

    private fun readJsonObject(path: String): JSONObject =
        assets.open(path).bufferedReader().use { JSONObject(it.readText()) }

    private fun parseDevicePack(json: JSONObject): DevicePack {
        val settingsPermits = json.optJSONArray("permittedSettings").orEmptyJsonArray().mapObjects { obj ->
            val ns = obj.optString("namespace")
            val key = obj.optString("key")
            if (ns.isBlank() || key.isBlank()) null else SettingsPermit(ns, key)
        }.toSet()

        return DevicePack(
            id = json.getString("id"),
            displayName = json.optString("displayName", json.getString("id")),
            vendorId = json.getInt("vendorId"),
            builtInProductId = json.getInt("builtInProductId"),
            permittedSetprops = json.optJSONArray("permittedSetprops").orEmptyJsonArray().toStringSet(),
            permittedSettings = settingsPermits,
            systemExtras = json.optJSONArray("systemExtras").orEmptyJsonArray().mapObjects { parseSystemExtra(it) },
            dockHooks = json.optJSONArray("dockHooks").orEmptyJsonArray().mapObjects(::parseHookAction),
            undockHooks = json.optJSONArray("undockHooks").orEmptyJsonArray().mapObjects(::parseHookAction),
        )
    }

    private fun parseSystemExtra(json: JSONObject): SystemExtraPack = SystemExtraPack(
        id = json.getString("id"),
        label = json.optString("label", json.getString("id")),
        description = json.optString("description", ""),
        dockActions = json.optJSONArray("dockActions").orEmptyJsonArray().mapObjects(::parseHookAction),
        undockActions = json.optJSONArray("undockActions").orEmptyJsonArray().mapObjects(::parseHookAction),
    )

    private fun parseEmulatorPack(json: JSONObject): EmulatorPack = EmulatorPack(
        id = json.getString("id"),
        displayName = json.optString("displayName", json.getString("id")),
        packageName = json.getString("packageName"),
        restartOnDock = json.optBoolean("restartOnDock", false),
        restartOnUndock = json.optBoolean("restartOnUndock", false),
        configPaths = json.optJSONArray("configPaths").orEmptyJsonArray().toStringList(),
        dockHooks = json.optJSONArray("dockHooks").orEmptyJsonArray().mapObjects(::parseHookAction),
        undockHooks = json.optJSONArray("undockHooks").orEmptyJsonArray().mapObjects(::parseHookAction),
        playerSetupWriter = json.optString("playerSetupWriter").ifBlank { null },
        playerSetupNote = json.optString("playerSetupNote").ifBlank { null },
    )

    private fun parseHookAction(json: JSONObject): HookAction? {
        val type = json.optString("type")
        if (type.isBlank()) return null
        return HookAction(
            type = type,
            title = json.optString("title").ifBlank { null },
            text = json.optString("text").ifBlank { null },
            packageName = json.optString("package").ifBlank { null },
            key = json.optString("key").ifBlank { null },
            value = json.optString("value").ifBlank { null },
            namespace = json.optString("namespace").ifBlank { null },
        )
    }

    private fun JSONArray?.orEmptyJsonArray(): JSONArray = this ?: JSONArray()

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).mapNotNull { index ->
            optString(index).takeIf { it.isNotBlank() }
        }

    private fun JSONArray.toStringSet(): Set<String> = toStringList().toSet()

    private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T?): List<T> =
        (0 until length()).mapNotNull { index ->
            val element = opt(index) as? JSONObject ?: return@mapNotNull null
            transform(element)
        }
}
