package com.odininputmirror.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.odininputmirror.R
import com.odininputmirror.domain.supervisor.LOW_PERCENT
import com.odininputmirror.ui.theme.dockColors

private const val CHUNKS = 4
private const val CHUNK_PERCENT = 25
private const val HALF_PERCENT = 50

/** How many of the battery's four chunks are filled: one for each quarter begun, and never none. */
internal fun batteryChunks(percent: Int): Int = ((percent + CHUNK_PERCENT - 1) / CHUNK_PERCENT).coerceIn(1, CHUNKS)

internal enum class BatteryCharge { Unknown, Low, Half, Good }

internal fun batteryCharge(percent: Int?): BatteryCharge =
    when {
        percent == null -> BatteryCharge.Unknown
        percent <= LOW_PERCENT -> BatteryCharge.Low
        percent <= HALF_PERCENT -> BatteryCharge.Half
        else -> BatteryCharge.Good
    }

/**
 * A battery in four chunks: green, yellow from half down and red when it is low. With no level ([percent]
 * null) it is grey with a question mark in it.
 * Screen readers are told which.
 */
@Composable
internal fun BatteryIcon(
    percent: Int?,
    modifier: Modifier = Modifier,
) {
    val color =
        when (batteryCharge(percent)) {
            BatteryCharge.Unknown -> MaterialTheme.colorScheme.onSurfaceVariant
            BatteryCharge.Low -> MaterialTheme.dockColors.statusBad
            BatteryCharge.Half -> MaterialTheme.dockColors.statusWait
            BatteryCharge.Good -> MaterialTheme.dockColors.statusGood
        }
    val label =
        if (percent == null) {
            stringResource(R.string.controllers_no_battery_info)
        } else {
            stringResource(R.string.controllers_battery, percent)
        }
    Canvas(modifier.semantics { contentDescription = label }.size(width = 24.dp, height = 12.dp)) {
        val line = 1.dp.toPx()
        val tip = 2.dp.toPx()
        val body = Size(size.width - tip, size.height)
        drawRoundRect(
            color = color,
            topLeft = Offset(line / 2, line / 2),
            size = Size(body.width - line, body.height - line),
            cornerRadius = CornerRadius(2.5.dp.toPx()),
            style = Stroke(line),
        )
        drawRect(color, Offset(body.width, size.height / 3), Size(tip * 3 / 4, size.height / 3))
        if (percent == null) {
            drawQuestionMark(color, body.width / 2)
            return@Canvas
        }
        val gap = 1.dp.toPx()
        val inset = line + gap
        val chunk = (body.width - 2 * inset - (CHUNKS - 1) * gap) / CHUNKS
        repeat(batteryChunks(percent)) { index ->
            drawRect(
                color = color,
                topLeft = Offset(inset + index * (chunk + gap), inset),
                size = Size(chunk, body.height - 2 * inset),
            )
        }
    }
}

/** Drawn rather than written, so it stays this size whatever the text size is. */
private fun DrawScope.drawQuestionMark(
    color: Color,
    x: Float,
) {
    val top = 2.7.dp.toPx()
    val hook = 3.4.dp.toPx()
    val mark =
        Path().apply {
            arcTo(Rect(x - hook / 2, top, x + hook / 2, top + hook), 180f, 270f, forceMoveTo = true)
            lineTo(x, 7.dp.toPx())
        }
    drawPath(mark, color, style = Stroke(1.2.dp.toPx()))
    drawCircle(color, 0.75.dp.toPx(), Offset(x, 8.9.dp.toPx()))
}
