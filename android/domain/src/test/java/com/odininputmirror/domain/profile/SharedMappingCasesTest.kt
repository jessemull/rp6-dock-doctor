package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mapping cases the daemon's host tests run against `mapping.c`, run against [BindingSimulator].
 * `golden/mapping-cases.txt` explains the format.
 */
class SharedMappingCasesTest {
    @Test
    fun theSimulatorAnswersEverySharedCaseAsTheDaemonDoes() {
        val cases = readCases()
        assertTrue("no cases", cases.isNotEmpty())
        cases.forEach(::run)
    }

    private fun run(case: Case) {
        assertTrue("${case.name} has no events", case.inputs.isNotEmpty())
        val simulator =
            BindingSimulator(
                ControllerMapping(case.bindings),
                case.source.keys,
                case.target.keys,
                case.source,
                case.target,
            )
        for (input in case.inputs) {
            assertEquals(
                "mapping-cases.txt:${input.line} ${case.name}",
                input.expected,
                simulator.apply(input.event),
            )
        }
    }

    private class Input(
        val line: Int,
        val event: PadEvent,
        val expected: List<PadEvent>,
    )

    private class Case(
        val name: String,
    ) {
        val source = mutableMapOf<Int, AxisRange>()
        val target = mutableMapOf<Int, AxisRange>()
        val bindings = mutableListOf<Binding>()
        val inputs = mutableListOf<Input>()
    }

    private fun readCases(): List<Case> {
        val file = checkNotNull(javaClass.getResource("/golden/mapping-cases.txt")) { "missing mapping-cases.txt" }
        val cases = mutableListOf<Case>()
        file.readText().lines().forEachIndexed { index, line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachIndexed
            val directive = line.substringBefore(' ')
            val rest = line.substringAfter(' ', "").trim()
            if (directive == "case") {
                cases += Case(rest)
            } else {
                read(cases.last(), directive, rest, index + 1)
            }
        }
        return cases
    }

    private fun read(
        case: Case,
        directive: String,
        rest: String,
        line: Int,
    ) {
        when (directive) {
            "source" -> case.source += axes(rest)
            "target" -> case.target += axes(rest)
            "bind" -> {
                check(case.inputs.isEmpty()) { "mapping-cases.txt:$line: bind after in" }
                val (from, to) = rest.split(' ')
                case.bindings += Binding(control(from), control(to))
            }
            "in" -> case.inputs += input(rest, line)
            else -> error("mapping-cases.txt:$line: unknown directive $directive")
        }
    }

    private fun axes(text: String): Map<Int, AxisRange> =
        text.split(' ').filter { it.isNotEmpty() }.associate { word ->
            val numbers = word.split(':').map(::number)
            check(numbers.size == 4) { "bad axis $word" }
            numbers[0] to AxisRange(numbers[1], numbers[2], numbers[3])
        }

    private fun control(word: String): ControlRef {
        val parts = word.split(':')
        val code = number(parts[1])
        return when (parts[0]) {
            "button" -> ControlRef.button(code)
            "axis" -> ControlRef.axis(code, number(parts[2]))
            "half" -> ControlRef.half(code, number(parts[2]))
            else -> error("unknown control $word")
        }
    }

    private fun input(
        text: String,
        line: Int,
    ): Input {
        val expected = text.substringAfter("->").trim()
        val events = if (expected == "none") emptyList() else expected.split(';').map(::event)
        return Input(line, event(text.substringBefore("->")), events)
    }

    private fun event(text: String): PadEvent {
        val (type, code, value) = text.trim().split(' ')
        val evdevType =
            when (type) {
                "key" -> 0x01
                "abs" -> 0x03
                else -> error("unknown event type $type")
            }
        return PadEvent(evdevType, number(code), number(value))
    }

    // Decimal or 0x hex, signed, as strtol reads it in the C runner.
    private fun number(text: String): Int = Integer.decode(text.removePrefix("+"))
}
