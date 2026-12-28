package com.odininputmirror.data.pack

import android.content.Context
import android.os.Build
import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.HookActionCatalog
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/** The only pack format this build reads. A pack of any other version is rejected, not guessed at. */
internal const val PACK_VERSION = 1

/** How the report that no pack names this model starts. */
internal const val NO_DEVICE_PACK = "no device pack names model"

/** Where packs are read from: the APK's assets in the app, the same files on disk in tests. */
internal interface PackSource {
    fun list(dir: String): List<String>

    fun open(path: String): InputStream
}

/**
 * Loads JSON packs shipped under `assets/packs/`.
 *
 * A pack that fails to parse, or carries a version other than [PACK_VERSION], is rejected whole and
 * reported through [problems], the hook event log, and logcat.
 */
class PackLoader internal constructor(
    private val source: PackSource,
    private val model: String,
) {
    constructor(context: Context) : this(AssetPackSource(context), Build.MODEL.orEmpty())

    fun loadActionCatalog(): HookActionCatalog =
        runCatching { parseActionCatalog(readJsonObject(ACTIONS_PATH)) }
            .onFailure { report("$ACTIONS_PATH rejected (every hook is skipped): ${it.message}", it) }
            .getOrElse { HookActionCatalog(PACK_VERSION, emptySet()) }

    /** The device pack for this handheld's model, or null when no pack names it. */
    fun loadDevicePack(): DevicePack? {
        val packs = loadAll(DEVICES_DIR, ::parseDevicePack)
        val matching = packs.filter { it.matches(model) }
        if (matching.size > 1) {
            report("model \"$model\" is named by ${matching.joinToString { it.id }}; using the first")
        }
        return matching.firstOrNull()
            ?: null.also { report("$NO_DEVICE_PACK \"$model\"; device hooks and extras are off") }
    }

    /** Every rejection reported so far, oldest first. The app keeps one loader per process. */
    fun problems(): List<String> = synchronized(reported) { reported.toList() }

    private fun <T> loadAll(
        dir: String,
        parse: (JSONObject) -> T,
    ): List<T> =
        source.list(dir).filter { it.endsWith(".json") }.sorted().mapNotNull { name ->
            runCatching { parse(readJsonObject("$dir/$name")) }
                .onFailure { report("$dir/$name rejected: ${it.message}", it) }
                .getOrNull()
        }

    private fun readJsonObject(path: String): JSONObject =
        source.open(path).bufferedReader().use { JSONObject(it.readText()) }

    private val reported = LinkedHashSet<String>()

    // Packs are re-read on every transition, so each problem is reported once.
    private fun report(
        problem: String,
        cause: Throwable? = null,
    ) {
        if (!synchronized(reported) { reported.add(problem) }) return
        AppLog.w(TAG, "Pack $problem", cause)
        HookEventLog.record("SKIP pack $problem")
    }

    private companion object {
        const val TAG = "PackLoader"
        const val ACTIONS_PATH = "packs/hooks/actions.json"
        const val DEVICES_DIR = "packs/devices"
    }
}

private class AssetPackSource(
    context: Context,
) : PackSource {
    private val assets = context.applicationContext.assets

    override fun list(dir: String): List<String> = assets.list(dir).orEmpty().toList()

    override fun open(path: String): InputStream = assets.open(path)
}

private fun DevicePack.matches(model: String): Boolean = models.any { it.equals(model.trim(), ignoreCase = true) }

private fun requireVersion(json: JSONObject) {
    require(json.has("version")) { "no version (this build reads version $PACK_VERSION)" }
    val version = json.getInt("version")
    require(version == PACK_VERSION) { "version $version (this build reads version $PACK_VERSION)" }
}

/** Pure JSON → pack parsing, shared by [PackLoader] and JVM tests. */
internal fun parseActionCatalog(json: JSONObject): HookActionCatalog {
    requireVersion(json)
    return HookActionCatalog(
        version = PACK_VERSION,
        allowedTypes = json.getJSONArray("allowedActionTypes").toStringList().toSet(),
    )
}

internal fun parseDevicePack(json: JSONObject): DevicePack {
    requireVersion(json)
    val models = json.getJSONArray("models").toStringList().toSet()
    require(models.isNotEmpty()) { "no models" }
    val settingsPermits =
        json
            .optJSONArray("permittedSettings")
            .orEmptyJsonArray()
            .mapObjects(::parseSettingsPermit)
            .toSet()

    val permittedSetprops =
        json
            .optJSONArray("permittedSetprops")
            .orEmptyJsonArray()
            .toStringList()
            .toSet()
    val systemExtras = json.optJSONArray("systemExtras").orEmptyJsonArray().mapObjects(::parseSystemExtra)
    systemExtras.forEach { extra ->
        val prop = extra.requiresPresentProp ?: return@forEach
        require(prop in permittedSetprops) { "extra ${extra.id} requires a property not in permittedSetprops" }
    }

    return DevicePack(
        id = json.getString("id"),
        displayName = json.optString("displayName", json.getString("id")),
        models = models,
        permittedSetprops = permittedSetprops,
        permittedSettings = settingsPermits,
        systemExtras = systemExtras,
        dockHooks = json.optJSONArray("dockHooks").orEmptyJsonArray().mapObjects(::parseHookAction),
        undockHooks = json.optJSONArray("undockHooks").orEmptyJsonArray().mapObjects(::parseHookAction),
    )
}

private fun parseSettingsPermit(json: JSONObject): SettingsPermit {
    val namespace = json.getString("namespace")
    val key = json.getString("key")
    require(namespace.isNotBlank() && key.isNotBlank()) { "a settings permit is blank" }
    return SettingsPermit(namespace, key)
}

private fun parseSystemExtra(json: JSONObject): SystemExtraPack =
    SystemExtraPack(
        id = json.getString("id"),
        label = json.optString("label", json.getString("id")),
        description = json.optString("description", ""),
        dockActions = json.optJSONArray("dockActions").orEmptyJsonArray().mapObjects(::parseHookAction),
        undockActions = json.optJSONArray("undockActions").orEmptyJsonArray().mapObjects(::parseHookAction),
        advanced = json.optBoolean("advanced", false),
        requiresPresentProp = json.optString("requiresPresentProp").ifBlank { null },
    )

private fun parseHookAction(json: JSONObject): HookAction {
    val type = json.optString("type")
    require(type.isNotBlank()) { "a hook has no type" }
    val required =
        when (type) {
            "notify" -> listOf("title")
            "forceStop", "launch" -> listOf("package")
            "setprop" -> listOf("key")
            "settings" -> listOf("namespace", "key")
            else -> emptyList()
        }
    required.forEach { field -> require(json.optString(field).isNotBlank()) { "a $type hook has no $field" } }
    if (type == "setprop" || type == "settings") require(json.has("value")) { "a $type hook has no value" }
    return HookAction(
        type = type,
        title = json.optString("title").ifBlank { null },
        text = json.optString("text").ifBlank { null },
        packageName = json.optString("package").ifBlank { null },
        key = json.optString("key").ifBlank { null },
        value = if (json.has("value")) json.getString("value") else null,
        namespace = json.optString("namespace").ifBlank { null },
    )
}

private fun JSONArray?.orEmptyJsonArray(): JSONArray = this ?: JSONArray()

private fun JSONArray.toStringList(): List<String> =
    (0 until length()).map { index ->
        getString(index).also { require(it.isNotBlank()) { "a list holds a blank string" } }
    }

private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    (0 until length()).map { index -> transform(getJSONObject(index)) }
