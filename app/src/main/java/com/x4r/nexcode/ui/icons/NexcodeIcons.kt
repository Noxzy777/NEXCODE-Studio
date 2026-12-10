package com.x4r.nexcode.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * NEXCODE's own vector icon set (REDESIGN.md P0: no Unicode glyphs as buttons).
 *
 * Drawn with Canvas at a single 1.5dp stroke so every icon shares the house
 * line weight. No Material stock icons are used — each shape is drawn here.
 * Color: TextSecondary by default, Accent only when active.
 */
enum class NexcodeIconKind {
    MENU, FOLDER, FILE, SEARCH, TERMINAL, CLOSE, CHEVRON_RIGHT, CHEVRON_DOWN,
    PLUS, SEND, BUILD, COMMAND, UNDO, REDO, SAVE, MORE, CHECK, WARNING,
    ERROR, CHAT, CODE, PREVIEW, GRAPH, SHIELD, REFRESH, BACK, FORWARD,
    SETTINGS, CONTROL_CENTER, MCP, MODEL
}

@Composable
fun NexcodeIcon(
    kind: NexcodeIconKind,
    modifier: Modifier = Modifier,
    tint: Color = NexcodePalette.TextSecondary,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.then(Modifier)) {
        // The Canvas is sized by the caller (typically Modifier.size(48.dp)
        // on the button, with the icon drawn inside via size param).
        val w = size.toPx()
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val s = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
        val unit = w / 24f // icons are drawn on a 24x24 grid, centered
        val ox = cx - 12f * unit
        val oy = cy - 12f * unit
        fun p(x: Float, y: Float) = Offset(ox + x * unit, oy + y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = s.width, cap = s.cap)
        fun circle(cxF: Float, cyF: Float, r: Float) = drawCircle(tint, radius = r * unit, center = p(cxF, cyF), style = s)
        when (kind) {
            NexcodeIconKind.MENU -> {
                line(4f, 6f, 20f, 6f); line(4f, 12f, 20f, 12f); line(4f, 18f, 20f, 18f)
            }
            NexcodeIconKind.FOLDER -> {
                val path = Path().apply {
                    moveTo(ox + 3f * unit, oy + 7f * unit)
                    lineTo(ox + 9f * unit, oy + 7f * unit)
                    lineTo(ox + 11f * unit, oy + 5f * unit)
                    lineTo(ox + 21f * unit, oy + 5f * unit)
                    lineTo(ox + 21f * unit, oy + 19f * unit)
                    lineTo(ox + 3f * unit, oy + 19f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
            }
            NexcodeIconKind.FILE -> {
                val path = Path().apply {
                    moveTo(ox + 6f * unit, oy + 3f * unit)
                    lineTo(ox + 14f * unit, oy + 3f * unit)
                    lineTo(ox + 18f * unit, oy + 7f * unit)
                    lineTo(ox + 18f * unit, oy + 21f * unit)
                    lineTo(ox + 6f * unit, oy + 21f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
                line(14f, 3f, 14f, 7f); line(14f, 7f, 18f, 7f)
            }
            NexcodeIconKind.SEARCH -> {
                circle(10.5f, 10.5f, 6.5f)
                line(15.5f, 15.5f, 20f, 20f)
            }
            NexcodeIconKind.TERMINAL -> {
                val path = Path().apply {
                    moveTo(ox + 3f * unit, oy + 4f * unit)
                    lineTo(ox + 21f * unit, oy + 4f * unit)
                    lineTo(ox + 21f * unit, oy + 20f * unit)
                    lineTo(ox + 3f * unit, oy + 20f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
                line(7f, 9f, 11f, 12f)
                line(11f, 15f, 7f, 12f)
                line(13f, 15f, 17f, 15f)
            }
            NexcodeIconKind.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            NexcodeIconKind.CHEVRON_RIGHT -> { line(9f, 6f, 15f, 12f); line(15f, 12f, 9f, 18f) }
            NexcodeIconKind.CHEVRON_DOWN -> { line(6f, 9f, 12f, 15f); line(12f, 15f, 18f, 9f) }
            NexcodeIconKind.PLUS -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
            NexcodeIconKind.SEND -> { line(12f, 19f, 12f, 5f); line(5f, 12f, 12f, 5f); line(19f, 12f, 12f, 5f) }
            NexcodeIconKind.BUILD -> {
                val path = Path().apply {
                    moveTo(ox + 7f * unit, oy + 4f * unit)
                    lineTo(ox + 17f * unit, oy + 4f * unit)
                    lineTo(ox + 17f * unit, oy + 10f * unit)
                    lineTo(ox + 7f * unit, oy + 10f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
                line(12f, 10f, 12f, 20f)
                line(8f, 20f, 16f, 20f)
            }
            NexcodeIconKind.COMMAND -> {
                drawCircle(tint, radius = 8.5f * unit, center = p(12f, 12f), style = s)
                line(12f, 7f, 12f, 17f)
                line(7f, 12f, 17f, 12f)
            }
            NexcodeIconKind.UNDO -> {
                val path = Path().apply {
                    moveTo(ox + 9f * unit, oy + 7f * unit)
                    lineTo(ox + 5f * unit, oy + 12f * unit)
                    lineTo(ox + 9f * unit, oy + 17f * unit)
                }
                drawPath(path, tint, style = s)
                line(5f, 12f, 19f, 12f)
            }
            NexcodeIconKind.REDO -> {
                val path = Path().apply {
                    moveTo(ox + 15f * unit, oy + 7f * unit)
                    lineTo(ox + 19f * unit, oy + 12f * unit)
                    lineTo(ox + 15f * unit, oy + 17f * unit)
                }
                drawPath(path, tint, style = s)
                line(19f, 12f, 5f, 12f)
            }
            NexcodeIconKind.SAVE -> {
                val path = Path().apply {
                    moveTo(ox + 5f * unit, oy + 4f * unit)
                    lineTo(ox + 19f * unit, oy + 4f * unit)
                    lineTo(ox + 19f * unit, oy + 20f * unit)
                    lineTo(ox + 5f * unit, oy + 20f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
                line(9f, 4f, 9f, 9f); line(15f, 4f, 15f, 9f); line(9f, 9f, 15f, 9f)
                line(9f, 14f, 15f, 14f)
            }
            NexcodeIconKind.MORE -> {
                drawCircle(tint, radius = 1.6f * unit, center = p(5f, 12f))
                drawCircle(tint, radius = 1.6f * unit, center = p(12f, 12f))
                drawCircle(tint, radius = 1.6f * unit, center = p(19f, 12f))
            }
            NexcodeIconKind.CHECK -> { line(5f, 12.5f, 10f, 17.5f); line(10f, 17.5f, 19f, 7f) }
            NexcodeIconKind.WARNING -> {
                val path = Path().apply {
                    moveTo(ox + 12f * unit, oy + 4f * unit)
                    lineTo(ox + 21f * unit, oy + 20f * unit)
                    lineTo(ox + 3f * unit, oy + 20f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
                line(12f, 10f, 12f, 15f)
                drawCircle(tint, radius = 1.2f * unit, center = p(12f, 18f))
            }
            NexcodeIconKind.ERROR -> {
                circle(12f, 12f, 9f)
                line(12f, 8f, 12f, 13f)
                drawCircle(tint, radius = 1.2f * unit, center = p(12f, 16.5f))
            }
            NexcodeIconKind.CHAT -> {
                val path = Path().apply {
                    moveTo(ox + 4f * unit, oy + 5f * unit)
                    lineTo(ox + 20f * unit, oy + 5f * unit)
                    lineTo(ox + 20f * unit, oy + 16f * unit)
                    lineTo(ox + 9f * unit, oy + 16f * unit)
                    lineTo(ox + 5f * unit, oy + 20f * unit)
                    lineTo(ox + 5f * unit, oy + 16f * unit)
                    lineTo(ox + 4f * unit, oy + 16f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
            }
            NexcodeIconKind.CODE -> { line(9f, 7f, 4f, 12f); line(4f, 12f, 9f, 17f); line(15f, 7f, 20f, 12f); line(20f, 12f, 15f, 17f) }
            NexcodeIconKind.PREVIEW -> {
                circle(12f, 12f, 3f)
                val path = Path().apply {
                    moveTo(ox + 2.5f * unit, oy + 12f * unit)
                    lineTo(ox + 21.5f * unit, oy + 12f * unit)
                }
                drawPath(path, tint, style = s)
            }
            NexcodeIconKind.GRAPH -> {
                drawCircle(tint, radius = 2.2f * unit, center = p(6f, 6f))
                drawCircle(tint, radius = 2.2f * unit, center = p(18f, 6f))
                drawCircle(tint, radius = 2.2f * unit, center = p(12f, 18f))
                line(8f, 7.5f, 10.5f, 16f); line(16f, 7.5f, 13.5f, 16f); line(8.2f, 6f, 15.8f, 6f)
            }
            NexcodeIconKind.SHIELD -> {
                val path = Path().apply {
                    moveTo(ox + 12f * unit, oy + 3f * unit)
                    lineTo(ox + 20f * unit, oy + 6f * unit)
                    lineTo(ox + 20f * unit, oy + 12f * unit)
                    lineTo(ox + 12f * unit, oy + 21f * unit)
                    lineTo(ox + 4f * unit, oy + 12f * unit)
                    lineTo(ox + 4f * unit, oy + 6f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
            }
            NexcodeIconKind.REFRESH -> {
                drawArc(tint, startAngle = -30f, sweepAngle = 280f, useCenter = false, topLeft = Offset(ox + 4f * unit, oy + 4f * unit), size = androidx.compose.ui.geometry.Size(16f * unit, 16f * unit), style = s)
                line(19f, 5f, 19f, 9f); line(19f, 9f, 15f, 9f)
            }
            NexcodeIconKind.BACK -> { line(15f, 6f, 9f, 12f); line(9f, 12f, 15f, 18f) }
            NexcodeIconKind.FORWARD -> { line(9f, 6f, 15f, 12f); line(15f, 12f, 9f, 18f) }
            // 1.0.0 glyphs (same system: 1.5dp stroke, 24x24 grid).
            NexcodeIconKind.SETTINGS -> {
                // Gear: hub circle + 8 teeth (radial ticks).
                circle(12f, 12f, 3.2f)
                for (i in 0 until 8) {
                    val a = Math.toRadians((i * 45).toDouble())
                    val cos = Math.cos(a).toFloat()
                    val sin = Math.sin(a).toFloat()
                    line(12f + 6f * cos, 12f + 6f * sin, 12f + 9f * cos, 12f + 9f * sin)
                }
            }
            NexcodeIconKind.CONTROL_CENTER -> {
                // Mixer sliders: three rails with a knob each.
                line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
                circle(9f, 7f, 2.2f); circle(15f, 12f, 2.2f); circle(7f, 17f, 2.2f)
            }
            NexcodeIconKind.MCP -> {
                // NEXCODEX diamond (sketch 02): rhombus + inner orbit tick.
                val path = Path().apply {
                    moveTo(ox + 12f * unit, oy + 3f * unit)
                    lineTo(ox + 21f * unit, oy + 12f * unit)
                    lineTo(ox + 12f * unit, oy + 21f * unit)
                    lineTo(ox + 3f * unit, oy + 12f * unit)
                    close()
                }
                drawPath(path, tint, style = s)
                drawCircle(tint, radius = 1.6f * unit, center = p(12f, 12f))
            }
            NexcodeIconKind.MODEL -> {
                // Stacked layers (model selector): three chevrons.
                line(12f, 4f, 20f, 8f); line(20f, 8f, 12f, 12f); line(12f, 12f, 4f, 8f); line(4f, 8f, 12f, 4f)
                line(4f, 13f, 12f, 17f); line(12f, 17f, 20f, 13f)
                line(4f, 18f, 12f, 22f); line(12f, 22f, 20f, 18f)
            }
        }
    }
}
