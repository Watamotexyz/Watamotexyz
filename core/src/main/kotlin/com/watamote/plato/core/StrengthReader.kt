package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Reads the strength that the game writes behind the ball while the player aims, such as "69%":
 * in white on a darkened box, in Open Sans SemiBold.
 */
object StrengthReader {
    /**
     * @param sharp pixels of the screen, not reduced
     * @param scale how many of them for one pixel of a [Frame]
     * @param ball its center in [sharp]
     * @param angle direction of the arrow
     */
    fun read(sharp: Frame, scale: Float, ball: Pt, angle: Float): Int? {
        val x = ball.x - DISTANCE * scale * cos(angle)
        val y = ball.y - DISTANCE * scale * sin(angle)
        val left = (x - HALF_WIDTH * scale).toInt().coerceAtLeast(0)
        val top = (y - HALF_HEIGHT * scale).toInt().coerceAtLeast(0)
        val right = (x + HALF_WIDTH * scale).toInt().coerceAtMost(sharp.width)
        val bottom = (y + HALF_HEIGHT * scale).toInt().coerceAtMost(sharp.height)
        if (right - left < 8 || bottom - top < 8) return null
        return number(whiteOn(sharp, Area(left, top, right, bottom), scale), DIGIT * scale, x - left)
    }

    /** How white each pixel is, compared with the box. */
    private fun whiteOn(sharp: Frame, a: Area, scale: Float): Ink {
        val w = a.width
        val h = a.height
        fun white(i: Int) = sharp.pixels[(a.top + i / w) * sharp.width + a.left + i % w].let { minOf(it.red, it.green, it.blue) }
        // The text covers less than half of the box.
        val inBox = (0 until w * h).filter { abs(it % w - w / 2) < 9 * scale && abs(it / w - h / 2) < 6 * scale }
        val ground = inBox.map(::white).sorted()[inBox.size / 2].coerceAtMost(200)
        return Ink(w, h, FloatArray(w * h) { ((white(it) - ground) / (255f - ground)).coerceIn(0f, 1f) })
    }

    /**
     * @param usual height of a digit
     * @param center where the middle of the text should be
     */
    private fun number(ink: Ink, usual: Float, center: Float): Int? {
        val shapes = ink.shapes.filter { it.height > 0.7f * usual && it.height < 1.5f * usual && it.width < it.height }
        for (s in shapes) ink.recognize(s, OpenSans.SEMI_BOLD)
        for (last in shapes) {
            if (last.character < 0 || !isPercent(ink, last)) continue
            var value = last.character
            var unit = 1
            var digits = 1
            var first = last
            while (true) {
                val before = shapes.firstOrNull { isJustBefore(it, first) } ?: break
                if (before.character < 0 || digits == 3) return null
                unit *= 10
                digits++
                value += before.character * unit
                first = before
            }
            if (value > 100 || first.character == 0 && digits > 1) return null
            // Each digit more moves the last one to the right: is there one that was not seen?
            val expected = center + (0.39f * digits - 0.98f) * last.height
            return value.takeIf { (last.x0 + last.x1) / 2f - expected < 0.27f * last.height }
        }
        return null
    }

    private fun isJustBefore(a: Ink.Shape, b: Ink.Shape) =
        a.x1 <= b.x0 + 1 && b.x0 - a.x1 < 0.45f * b.height && abs(a.y0 - b.y0) <= 0.12f * b.height && abs(a.y1 - b.y1) <= 0.12f * b.height

    /** Is there a percent sign right after this digit? */
    private fun isPercent(ink: Ink, after: Ink.Shape): Boolean {
        val middle = (after.x0 + after.x1) / 2f + 0.98f * after.height
        val reach = (0.15f * after.height).roundToInt()
        return (-reach..reach).any {
            Ink.likeness(ink.cells(middle + it, after.y0.toFloat(), after.y1.toFloat(), PERCENT_WIDTH, null), OpenSans.PERCENT) > 0.65f
        }
    }

    /** From the ball to the middle of the text, in pixels of a [Frame]. */
    private const val DISTANCE = 18f
    private const val HALF_WIDTH = 22f
    private const val HALF_HEIGHT = 13f
    /** Height of a digit. */
    private const val DIGIT = 8.8f
    private const val PERCENT_WIDTH = 16
}
