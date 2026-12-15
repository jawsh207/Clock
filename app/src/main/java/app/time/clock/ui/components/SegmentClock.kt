package app.time.clock.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.tan

/**
 * Digits drawn the way a bedside alarm clock shows them: seven slanted segments each, with the
 * unlit segments faintly visible behind, like the glass of a real display. It is drawn, not set
 * in a font, so it takes the theme's colours and stays sharp at any size.
 *
 * [text] may hold digits, ':' and ' ' (a blank digit, whose unlit segments still show).
 * [colonOn] blinks the colon. [description] is what a screen reader says.
 */
@Composable
fun SegmentClock(
    text: String,
    lit: Color,
    unlit: Color,
    description: String,
    modifier: Modifier = Modifier,
    colonOn: Boolean = true,
) {
    val cells = text.toList()
    val unitsWide = cells.sumOf { cellWidth(it).toDouble() }.toFloat() - GAP
    Canvas(
        modifier
            .aspectRatio((unitsWide + SLANT_EXTRA) / HEIGHT)
            .semantics { contentDescription = description },
    ) {
        val unit = size.height / HEIGHT
        var x = 0f
        cells.forEach { cell ->
            when (cell) {
                ':' -> drawColon(x, unit, if (colonOn) lit else unlit)
                else -> drawDigit(cell, x, unit, lit, unlit)
            }
            x += cellWidth(cell) * unit
        }
    }
}

/** Sizes in digit units: a digit is 1 wide and [HEIGHT] tall. */
private const val HEIGHT = 1.9f
private const val THICK = 0.2f
private const val GAP = 0.28f
private const val COLON_WIDTH = 0.42f
private const val SPLIT = 0.035f

/** The slant of the digits, as on most alarm clocks, and the room it takes on the right. */
private val SLANT = tan(Math.toRadians(7.0)).toFloat()
private val SLANT_EXTRA = HEIGHT * SLANT

private fun cellWidth(cell: Char): Float = if (cell == ':') COLON_WIDTH + GAP else 1f + GAP

/** Which segments each digit lights: a top, b top right, c bottom right, d bottom, e bottom left, f top left, g middle. */
private val DIGITS = mapOf(
    '0' to "abcdef", '1' to "bc", '2' to "abdeg", '3' to "abcdg", '4' to "bcfg",
    '5' to "acdfg", '6' to "acdefg", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg",
)

private fun DrawScope.drawDigit(cell: Char, left: Float, unit: Float, lit: Color, unlit: Color) {
    val on = DIGITS[cell].orEmpty()
    "abcdefg".forEach { segment ->
        drawPath(segmentPath(segment, left, unit), if (segment in on) lit else unlit)
    }
}

private fun DrawScope.drawColon(left: Float, unit: Float, color: Color) {
    val dot = THICK * unit
    val centreX = left + COLON_WIDTH / 2 * unit
    listOf(HEIGHT * 0.32f, HEIGHT * 0.68f).forEach { y ->
        val cy = y * unit
        val path = Path().apply {
            moveTo(slant(centreX - dot / 2, cy - dot / 2, unit), cy - dot / 2)
            lineTo(slant(centreX + dot / 2, cy - dot / 2, unit), cy - dot / 2)
            lineTo(slant(centreX + dot / 2, cy + dot / 2, unit), cy + dot / 2)
            lineTo(slant(centreX - dot / 2, cy + dot / 2, unit), cy + dot / 2)
            close()
        }
        drawPath(path, color)
    }
}

/** Leans a point to the right the higher it is, so the digit slants. */
private fun slant(x: Float, y: Float, unit: Float): Float = x + (HEIGHT * unit - y) * SLANT

/** One segment: a long hexagon with pointed ends, between two corners of the digit. */
private fun segmentPath(segment: Char, left: Float, unit: Float): Path {
    val t = THICK * unit
    val l = left + t / 2
    val r = left + unit - t / 2
    val top = t / 2
    val mid = HEIGHT * unit / 2
    val bottom = HEIGHT * unit - t / 2
    val (from, to) = when (segment) {
        'a' -> Offset(l, top) to Offset(r, top)
        'g' -> Offset(l, mid) to Offset(r, mid)
        'd' -> Offset(l, bottom) to Offset(r, bottom)
        'f' -> Offset(l, top) to Offset(l, mid)
        'b' -> Offset(r, top) to Offset(r, mid)
        'e' -> Offset(l, mid) to Offset(l, bottom)
        else -> Offset(r, mid) to Offset(r, bottom)
    }
    val split = SPLIT * unit
    val half = t / 2
    val points = if (from.y == to.y) {
        val x0 = from.x + split
        val x1 = to.x - split
        val y = from.y
        listOf(
            Offset(x0, y), Offset(x0 + half, y - half), Offset(x1 - half, y - half),
            Offset(x1, y), Offset(x1 - half, y + half), Offset(x0 + half, y + half),
        )
    } else {
        val y0 = from.y + split
        val y1 = to.y - split
        val x = from.x
        listOf(
            Offset(x, y0), Offset(x + half, y0 + half), Offset(x + half, y1 - half),
            Offset(x, y1), Offset(x - half, y1 - half), Offset(x - half, y0 + half),
        )
    }
    return Path().apply {
        points.forEachIndexed { index, point ->
            val px = slant(point.x, point.y, unit)
            if (index == 0) moveTo(px, point.y) else lineTo(px, point.y)
        }
        close()
    }
}
