package com.odininputmirror.protocol

/**
 * One binding row: `[source_kind, source_code, source_dir, target_kind, target_code, target_dir]`.
 * Kind is `0` a button, `1` a whole axis, `2` one half of an axis; codes are evdev numbers.
 */
data class BindingRow(
    val sourceKind: Int,
    val sourceCode: Int,
    val sourceDir: Int,
    val targetKind: Int,
    val targetCode: Int,
    val targetDir: Int,
)

/**
 * The live config the daemon re-reads on `reload` (`input_mirror.config.json`).
 *
 * Every value is a boolean or a number the app produced itself, so there is nothing to escape and no
 * JSON library to pull in. The daemon reads it with a scanner of matching simplicity.
 */
data class DaemonConfig(
    val generation: Long,
    val homeAsBack: Boolean,
    val comboHoldKillApp: Boolean,
    val virtualMouse: Boolean,
    val bindings: List<BindingRow> = emptyList(),
    /** Dock Pad 2–4 tables, by player number. A player left out gets an empty table. */
    val extraBindings: Map<Int, List<BindingRow>> = emptyMap(),
    val selectL1Back: Boolean = false,
) {
    // Every table is written even when empty: the daemon rebuilds its tables from whatever the
    // document names, so leaving a key out clears that mapping instead of keeping it.
    fun encode(): String {
        val extras =
            EXTRA_SLOTS.joinToString(
                "",
            ) { slot -> ",\n    \"bindings_$slot\": [${rows(extraBindings[slot].orEmpty())}]" }
        return "{\n" +
            "  \"generation\": $generation,\n" +
            "  \"home_as_back\": $homeAsBack,\n" +
            "  \"combo_hold_kill_app\": $comboHoldKillApp,\n" +
            "  \"select_l1_back\": $selectL1Back,\n" +
            "  \"virtual_mouse\": $virtualMouse,\n" +
            "  \"mapping\": {\n" +
            "    \"bindings\": [${rows(bindings)}]$extras\n" +
            "  }\n" +
            "}\n"
    }

    private fun rows(list: List<BindingRow>) =
        list.joinToString(", ") { b ->
            "[${b.sourceKind}, ${b.sourceCode}, ${b.sourceDir}, ${b.targetKind}, ${b.targetCode}, ${b.targetDir}]"
        }

    private companion object {
        val EXTRA_SLOTS = 2..4
    }
}
