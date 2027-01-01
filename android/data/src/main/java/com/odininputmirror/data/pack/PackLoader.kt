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
            .onFailure { report(PackIssue.ActionsRejected(ACTIONS_PATH, it.packFault()), it) }
            .getOrElse { HookActionCatalog(PACK_VERSION, emptySet()) }

    // The packs ship in the APK, so they are read once.
    private val devicePack by lazy { readDevicePack() }

    /** The device pack for this handheld's model, or null when no pack names it. */
    fun loadDevicePack(): DevicePack? = devicePack

    private fun readDevicePack(): DevicePack? {
        val packs = loadAll(DEVICES_DIR, ::parseDevicePack)
        val matching = packs.filter { it.matches(model) }
        if (matching.size > 1) {
            report(PackIssue.ModelNamedTwice(model, matching.map { it.id }))
        }
        return matching.firstOrNull()
            ?: null.also { report(PackIssue.NoDevicePack(model)) }
    }

    /** Every rejection reported so far, oldest first. The app keeps one loader per process. */
    fun problems(): List<PackIssue> = synchronized(reported) { reported.toList() }

    private fun <T> loadAll(
        dir: String,
        parse: (JSONObject) -> T,
    ): List<T> =
        source.list(dir).filter { it.endsWith(".json") }.sorted().mapNotNull { name ->
            runCatching { parse(readJsonObject("$dir/$name")) }
                .onFailure { report(PackIssue.Rejected("$dir/$name", it.packFault()), it) }
                .getOrNull()
        }

    private fun readJsonObject(path: String): JSONObject =
        source.open(path).bufferedReader().use { JSONObject(it.readText()) }

    private val reported = LinkedHashSet<PackIssue>()

    // The action catalog is re-read, so each problem is reported once.
    private fun report(
        problem: PackIssue,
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
    packRequire(json.has("version")) { PackFault.NoVersion(PACK_VERSION) }
    val version = json.getInt("version")
    packRequire(version == PACK_VERSION) { PackFault.WrongVersion(version, PACK_VERSION) }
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
    packRequire(models.isNotEmpty()) { PackFault.NoModels }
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
        packRequire(prop in permittedSetprops) { PackFault.ExtraNeedsUnlistedProp(extra.id) }
    }
    systemExtras.forEach { extra ->
        packRequire(extra.optionsHoldTogether(systemExtras)) { PackFault.ExtraOptionsInvalid(extra.id) }
    }
    val chargingRewrites = json.optJSONArray("chargingRewrites").orEmptyJsonArray().mapObjects(::parseHookAction)
    chargingRewrites.forEach { rewrite ->
        // Only these can be watched without the privileged service.
        packRequire(rewrite.type == "settings" && rewrite.namespace == "system") {
            PackFault.HookMissing(rewrite.type, "namespace")
        }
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
        chargingRewrites = chargingRewrites,
    )
}

private fun parseSettingsPermit(json: JSONObject): SettingsPermit {
    val namespace = json.getString("namespace")
    val key = json.getString("key")
    packRequire(namespace.isNotBlank() && key.isNotBlank()) { PackFault.BlankPermit }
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
        options = json.optJSONArray("options").orEmptyJsonArray().mapObjects(::parseExtraOption),
        firmwareRewrites =
            json.optJSONArray("firmwareRewrites").orEmptyJsonArray().mapObjects(::parseFirmwareRewrite),
    )

internal fun parseHookAction(json: JSONObject): HookAction {
    val type = json.optString("type")
    packRequire(type.isNotBlank()) { PackFault.NoHookType }
    val required =
        when (type) {
            "forceStop", "launch" -> listOf("package")
            "setprop" -> listOf("key")
            "settings" -> listOf("namespace", "key")
            else -> emptyList()
        }
    required.forEach { field ->
        packRequire(json.optString(field).isNotBlank()) { PackFault.HookMissing(type, field) }
    }
    // A notice is titled by its own words or by a key into the app's.
    if (type == "notify") {
        val titled = json.optString("title").isNotBlank() || json.optString("titleKey").isNotBlank()
        packRequire(titled) { PackFault.HookMissing(type, "title") }
    }
    if (type == "setprop" || type == "settings" || type == "dnd") {
        packRequire(json.has("value")) { PackFault.HookMissing(type, "value") }
    }
    return HookAction(
        type = type,
        title = json.optString("title").ifBlank { null },
        text = json.optString("text").ifBlank { null },
        titleKey = json.optString("titleKey").ifBlank { null },
        textKey = json.optString("textKey").ifBlank { null },
        packageName = json.optString("package").ifBlank { null },
        key = json.optString("key").ifBlank { null },
        value = if (json.has("value")) json.getString("value") else null,
        namespace = json.optString("namespace").ifBlank { null },
    )
}

internal fun JSONArray?.orEmptyJsonArray(): JSONArray = this ?: JSONArray()

internal fun JSONArray.toStringList(): List<String> =
    (0 until length()).map { index ->
        getString(index).also { packRequire(it.isNotBlank()) { PackFault.BlankInList } }
    }

internal fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    (0 until length()).map { index -> transform(getJSONObject(index)) }
