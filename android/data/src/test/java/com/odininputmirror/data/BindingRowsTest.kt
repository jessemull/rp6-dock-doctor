package com.odininputmirror.data

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.protocol.BindingRow
import com.odininputmirror.protocol.DaemonConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BindingRowsTest {
    @Test
    fun configRowsMatchTheShapeTheDaemonParses() {
        val mapping =
            ControllerMapping(
                listOf(
                    Binding(ControlRef.button(304), ControlRef.button(307)),
                    Binding(ControlRef.half(2, 1), ControlRef.button(312)),
                ),
            )

        assertEquals(
            listOf(BindingRow(0, 304, 0, 0, 307, 0), BindingRow(2, 2, 1, 0, 312, 0)),
            mapping.configBindingRows(),
        )
    }

    @Test
    fun anEmptyMappingProducesAnEmptyConfigTable() {
        // Written as an empty table rather than omitted: the daemon rebuilds from what the document
        // names, so leaving it out would keep a mapping the user just cleared.
        val config = DaemonConfig(1, false, false, false, ControllerMapping().configBindingRows())
        assertTrue(config.encode().contains("\"bindings\": []"))
    }
}
