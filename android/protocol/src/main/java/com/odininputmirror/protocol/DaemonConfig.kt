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
) {
    // `bindings` is written even when empty: the daemon rebuilds its table from whatever the
    // document names, so leaving the key out clears the mapping instead of keeping it.
    fun encode(): String {
        val rows =
            bindings.joinToString(", ") { b ->
                "[${b.sourceKind}, ${b.sourceCode}, ${b.sourceDir}, ${b.targetKind}, ${b.targetCode}, ${b.targetDir}]"
            }
        return """
            {
              "generation": $generation,
              "home_as_back": $homeAsBack,
              "combo_hold_kill_app": $comboHoldKillApp,
              "virtual_mouse": $virtualMouse,
              "mapping": {
                "bindings": [$rows]
              }
            }
            """.trimIndent() + "\n"
    }
}
