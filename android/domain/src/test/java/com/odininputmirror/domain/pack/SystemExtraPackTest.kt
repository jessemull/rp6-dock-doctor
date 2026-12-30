package com.odininputmirror.domain.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SystemExtraPackTest {
    private val action = HookAction(type = "setprop", key = "persist.example", value = "1")
    private val extra = SystemExtraPack("fan", "Fan", "Runs the fan", listOf(action), emptyList())
    private val pack =
        DevicePack(
            id = "example",
            displayName = "Example",
            models = setOf("Model"),
            permittedSetprops = setOf("persist.example"),
            permittedSettings = setOf(SettingsPermit("system", "key")),
            systemExtras = listOf(extra),
            dockHooks = listOf(action),
            undockHooks = emptyList(),
        )

    @Test
    fun anExtraIsOrdinaryAndAlwaysOfferedUnlessThePackSaysOtherwise() {
        assertFalse(extra.advanced)
        assertNull(extra.requiresPresentProp)
    }

    @Test
    fun anActionCarriesOnlyTheFieldsItsTypeUses() {
        val carried =
            with(
                pack.systemExtras
                    .single()
                    .dockActions
                    .single(),
            ) { listOf(type, key, value) }

        assertEquals(listOf("setprop", "persist.example", "1"), carried)
        listOf(action.title, action.text, action.packageName, action.namespace, action.titleKey, action.textKey)
            .forEach { assertNull(it) }
    }

    @Test
    fun aCatalogNamesTheAllowedActionTypes() {
        val catalog = HookActionCatalog(1, setOf("setprop"))

        assertEquals(true, action.type in catalog.allowedTypes)
    }
}
