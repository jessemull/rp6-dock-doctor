package com.odininputmirror.domain.pack

import com.odininputmirror.domain.model.MirrorSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WantedExtrasTest {
    private val dock =
        MirrorSettings(
            systemExtrasEnabled = true,
            enabledSystemExtraIds = listOf("lights"),
            systemExtraChoices = mapOf("fan" to "sport"),
        )

    @Test
    fun `switches and choices are wanted in pack order`() {
        val wanted = PACK.wantedExtras(dock.copy(systemExtraChoices = mapOf("fan" to "sport", "mode" to "high")))

        assertEquals(listOf("mode", "fan", "lights"), wanted.keys.toList())
        assertEquals("5", wanted.getValue("fan").single().value)
    }

    @Test
    fun `nothing is wanted while Use Extras is off`() {
        assertTrue(PACK.wantedExtras(dock.copy(systemExtrasEnabled = false)).isEmpty())
    }

    @Test
    fun `an option this build does not have matches the handheld`() {
        val wanted = PACK.wantedExtras(dock.copy(systemExtraChoices = mapOf("fan" to "turbo", "gone" to "x")))

        assertEquals(setOf("lights"), wanted.keys)
    }

    @Test
    fun `an option is wanted only while what it requires is chosen`() {
        fun fanWith(vararg others: Pair<String, String>) =
            "fan" in PACK.wantedExtras(dock.copy(systemExtraChoices = mapOf("fan" to "off", *others)))

        assertTrue(fanWith("mode" to "standard"))
        assertTrue(!fanWith("mode" to "high"))
        assertTrue(!fanWith())
    }

    @Test
    fun `the saved number is used within its range and a default without one`() {
        fun speed(saved: Int?) =
            PACK
                .wantedExtras(
                    dock.copy(
                        systemExtraChoices = mapOf("fan" to "customize"),
                        systemExtraNumbers = listOfNotNull(saved?.let { "fan" to it }).toMap(),
                    ),
                ).getValue("fan")
                .map { it.value }

        assertEquals(listOf("70", "6"), speed(70))
        assertEquals(listOf("100", "6"), speed(400))
        assertEquals(listOf("50", "6"), speed(null))
    }

    @Test
    fun `an extra changes every setting of its options and each one once`() {
        val fan = PACK.systemExtras.single { it.id == "fan" }

        assertEquals(listOf("settings:system:fan_mode", "settings:system:fan_speed"), fan.changes.map { it.target })
    }

    private companion object {
        fun put(
            key: String,
            value: String,
        ) = HookAction("settings", namespace = "system", key = key, value = value)

        fun extra(
            id: String,
            actions: List<HookAction> = emptyList(),
            options: List<ExtraOption> = emptyList(),
        ) = SystemExtraPack(id, id, "", actions, emptyList(), options = options)

        val PACK =
            DevicePack(
                id = "test",
                displayName = "test",
                models = setOf("Test"),
                permittedSetprops = emptySet(),
                permittedSettings = emptySet(),
                systemExtras =
                    listOf(
                        extra(
                            "mode",
                            options =
                                listOf(
                                    ExtraOption("standard", "Standard", listOf(put("mode", "0"))),
                                    ExtraOption("high", "High", listOf(put("mode", "2"))),
                                ),
                        ),
                        extra(
                            "fan",
                            options =
                                listOf(
                                    ExtraOption(
                                        "off",
                                        "Off",
                                        listOf(put("fan_mode", "0")),
                                        requires = OptionRequirement("mode", setOf("standard")),
                                    ),
                                    ExtraOption("sport", "Sport", listOf(put("fan_mode", "5"))),
                                    ExtraOption(
                                        "customize",
                                        "Customize",
                                        listOf(put("fan_speed", ExtraOption.NUMBER_VALUE), put("fan_mode", "6")),
                                        number = ExtraNumber(0, 100, 50),
                                    ),
                                ),
                        ),
                        extra("lights", actions = listOf(put("lights", "0,0"))),
                    ),
                dockHooks = emptyList(),
                undockHooks = emptyList(),
            )
    }
}
