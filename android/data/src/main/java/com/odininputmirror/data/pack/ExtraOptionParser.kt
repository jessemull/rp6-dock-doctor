package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.DockedValue
import com.odininputmirror.domain.pack.ExtraNumber
import com.odininputmirror.domain.pack.ExtraOption
import com.odininputmirror.domain.pack.FirmwareRewrite
import com.odininputmirror.domain.pack.OptionRequirement
import com.odininputmirror.domain.pack.SystemExtraPack
import org.json.JSONObject

internal fun parseExtraOption(json: JSONObject): ExtraOption =
    ExtraOption(
        id = json.getString("id"),
        label = json.optString("label", json.getString("id")),
        dockActions = json.getJSONArray("dockActions").mapObjects(::parseHookAction),
        number =
            json.optJSONObject("number")?.let {
                ExtraNumber(min = it.getInt("min"), max = it.getInt("max"), default = it.getInt("default"))
            },
        requires =
            json.optJSONObject("requires")?.let {
                OptionRequirement(it.getString("extra"), it.getJSONArray("options").toStringList().toSet())
            },
    )

internal fun parseFirmwareRewrite(json: JSONObject): FirmwareRewrite =
    FirmwareRewrite(
        // No value of its own, so it is checked as the write it stands for.
        action = parseHookAction(JSONObject(json.toString()).put("value", "")).copy(value = null),
        docked =
            json.optJSONObject("docked")?.let {
                DockedValue(
                    insteadOf = it.getString("insteadOf"),
                    value = it.getString("value"),
                    exceptOptions =
                        it
                            .optJSONArray("exceptOptions")
                            .orEmptyJsonArray()
                            .toStringList()
                            .toSet(),
                )
            },
    )

internal fun SystemExtraPack.optionsHoldTogether(all: List<SystemExtraPack>): Boolean {
    val switchOrList = dockActions.isEmpty() || options.isEmpty()
    val idsDiffer = options.distinctBy { it.id }.size == options.size
    val exceptionsExist =
        firmwareRewrites.all { rewrite -> options.map { it.id }.containsAll(rewrite.docked?.exceptOptions.orEmpty()) }
    return switchOrList && idsDiffer && exceptionsExist && options.all { it.holdsTogether(all) }
}

private fun ExtraOption.holdsTogether(all: List<SystemExtraPack>): Boolean {
    val numberUsed = dockActions.any { it.value == ExtraOption.NUMBER_VALUE }
    val rangeWorks = number?.let { it.min <= it.default && it.default <= it.max } ?: true
    val requirementExists =
        requires?.let { need ->
            val offered = all.firstOrNull { it.id == need.extraId }?.options.orEmpty()
            need.optionIds.isNotEmpty() && offered.map { it.id }.containsAll(need.optionIds)
        } ?: true
    return dockActions.isNotEmpty() && numberUsed == (number != null) && rangeWorks && requirementExists
}
