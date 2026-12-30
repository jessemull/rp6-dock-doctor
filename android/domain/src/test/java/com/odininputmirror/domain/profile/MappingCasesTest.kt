package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs golden/mapping-cases.txt, which the daemon's native tests run through mapping.c, so what the
 * app shows for a mapping cannot drift from what the daemon does.
 */
class MappingCasesTest {
    @Test
    fun theSimulatorAgreesWithTheDaemon() {
        val cases = cases()
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val simulator =
                BindingSimulator(
                    ControllerMapping(case.bindings),
                    case.source.keys,
                    case.target.keys,
                    case.source,
                    case.target,
                )
            for ((event, expected) in case.steps) {
                assertEquals("${case.name}: $event", expected, simulator.apply(event))
            }
        }
    }

    private class Case(
        val name: String,
    ) {
        val source = mutableMapOf<Int, AxisRange>()
        val target = mutableMapOf<Int, AxisRange>()
        val bindings = mutableListOf<Binding>()
        val steps = mutableListOf<Pair<PadEvent, MutableList<PadEvent>>>()
    }

    private fun cases(): List<Case> {
        val file = checkNotNull(javaClass.getResource("/golden/mapping-cases.txt")) { "missing mapping cases" }
        val cases = mutableListOf<Case>()
        for (line in file.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }) {
            val word = line.substringBefore(' ')
            if (word == "case") {
                cases += Case(line.substringAfter(' '))
                continue
            }
            val v = line.split(' ').drop(1).map { it.toInt() }
            val case = cases.last()
            when (word) {
                "source" -> case.source[v[0]] = AxisRange(v[1], v[2], v[3])
                "target" -> case.target[v[0]] = AxisRange(v[1], v[2], v[3])
                "bind" -> case.bindings += Binding(control(v.take(3)), control(v.drop(3)))
                "in" -> case.steps += PadEvent(v[0], v[1], v[2]) to mutableListOf()
                "out" -> case.steps.last().second += PadEvent(v[0], v[1], v[2])
                else -> error("unreadable line: $line")
            }
        }
        return cases
    }

    private fun control(v: List<Int>) = ControlRef(ControlKind.entries.first { it.wire == v[0] }, v[1], v[2])
}
