package com.gasp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import kotlin.math.sin

internal enum class GaspIconKind { Collection, Table, Storage, Settings, Photo, Inspector, Search }

/** Small decorative icons use the active theme; accessible names belong to their controls. */
@Composable
internal fun GaspIcon(kind: GaspIconKind, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val scale = this.size.minDimension / 24f
        val stroke = 1.8f * scale
        fun point(x: Number, y: Number) = Offset(x.toFloat() * scale, y.toFloat() * scale)
        fun line(x1: Number, y1: Number, x2: Number, y2: Number) = drawLine(color, point(x1, y1), point(x2, y2), stroke, StrokeCap.Round)
        fun rectangle(x: Float, y: Float, w: Float, h: Float, radius: Float = 2f) = drawRoundRect(color, point(x, y), Size(w * scale, h * scale), CornerRadius(radius * scale), style = Stroke(stroke))
        when (kind) {
            GaspIconKind.Collection -> {
                line(4, 4, 4, 20); line(9, 4, 9, 20); line(14, 5, 14, 20); line(18, 5, 21, 20)
            }
            GaspIconKind.Table -> {
                rectangle(3f, 3f, 18f, 18f); line(3, 9, 21, 9); line(10, 3, 10, 21)
            }
            GaspIconKind.Storage -> {
                val folder = Path().apply { moveTo(3f * scale, 8f * scale); lineTo(3f * scale, 20f * scale); lineTo(21f * scale, 20f * scale); lineTo(21f * scale, 8f * scale); lineTo(11f * scale, 8f * scale); lineTo(9f * scale, 5f * scale); lineTo(3f * scale, 5f * scale); close() }
                drawPath(folder, color, style = Stroke(stroke))
            }
            GaspIconKind.Settings -> {
                drawCircle(color, radius = 6.5f * scale, center = point(12, 12), style = Stroke(stroke))
                drawCircle(color, radius = 2.2f * scale, center = point(12, 12), style = Stroke(stroke))
                repeat(8) { i ->
                    val a = i * Math.PI / 4
                    line(12 + 7.2 * cos(a), 12 + 7.2 * sin(a), 12 + 9.3 * cos(a), 12 + 9.3 * sin(a))
                }
            }
            GaspIconKind.Photo -> {
                rectangle(3f, 3f, 18f, 18f, 2.5f)
                drawCircle(color, radius = 2f * scale, center = point(16, 8), style = Stroke(stroke))
                line(4, 18, 9, 13); line(9, 13, 13, 17); line(13, 17, 15, 15); line(15, 15, 20, 20)
            }
            GaspIconKind.Inspector -> {
                rectangle(3f, 3f, 18f, 18f); line(15, 3, 15, 21)
            }
            GaspIconKind.Search -> {
                drawCircle(color, radius = 6.5f * scale, center = point(10, 10), style = Stroke(stroke)); line(15, 15, 20, 20)
            }
        }
    }
}
