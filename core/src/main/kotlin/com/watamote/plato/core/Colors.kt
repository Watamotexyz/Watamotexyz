package com.watamote.plato.core

import kotlin.math.abs

internal val Int.red get() = (this shr 16) and 0xff
internal val Int.green get() = (this shr 8) and 0xff
internal val Int.blue get() = this and 0xff

fun argb(r: Int, g: Int, b: Int): Int = (0xff shl 24) or (r shl 16) or (g shl 8) or b

internal fun Int.near(r: Int, g: Int, b: Int, tolerance: Int): Boolean =
    abs(red - r) + abs(green - g) + abs(blue - b) <= tolerance

internal fun Int.near(other: Int, tolerance: Int) = near(other.red, other.green, other.blue, tolerance)

internal fun saturation(c: Int): Float {
    val max = maxOf(c.red, c.green, c.blue)
    return if (max == 0) 0f else (max - minOf(c.red, c.green, c.blue)).toFloat() / max
}

internal fun brightness(c: Int): Float = maxOf(c.red, c.green, c.blue) / 255f

internal fun hue(c: Int): Float {
    val r = c.red
    val g = c.green
    val b = c.blue
    val max = maxOf(r, g, b)
    val d = (max - minOf(r, g, b)).toFloat()
    if (d == 0f) return 0f
    val h = when (max) {
        r -> (g - b) / d
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    return if (h < 0f) h + 360f else h
}

/** Answers about colors, which are most often the same ones again and again. */
internal class ColorMemo(private val answer: Answer) {
    fun interface Answer {
        fun of(color: Int): Int
    }

    /** No pixel is transparent: 0 is none. */
    private val colors = IntArray(SIZE)
    private val answers = IntArray(SIZE)

    operator fun get(color: Int): Int {
        val at = color * SPREAD ushr SHIFT
        if (colors[at] != color) {
            answers[at] = answer.of(color)
            colors[at] = color
        }
        return answers[at]
    }

    private companion object {
        const val SHIFT = 21
        const val SIZE = 1 shl 32 - SHIFT
        /** Sends colors that are close far from each other. */
        const val SPREAD = -0x61c88647
    }
}

/** Colors measured on real Plato mini golf screenshots (winter map pack). */
internal object Palette {
    /** Brick walls, identical on every map seen so far. */
    fun isBrick(c: Int): Boolean =
        c.red in 150..240 && c.green in 85..165 && c.blue <= 95 &&
            c.red - c.green in 48..110 && c.green - c.blue >= 38

    private class Floor(val ground: Ground, val color: Int)

    private val floors = arrayOf(
        Floor(Ground.ICE, argb(196, 227, 245)),
        Floor(Ground.ICE, argb(128, 148, 159)), // shadow of a wall
        Floor(Ground.ICE, argb(106, 123, 131)), // start zone
        Floor(Ground.ICE, argb(157, 184, 196)), // light squares of the start zone
        Floor(Ground.GRASS, argb(133, 184, 21)),
        Floor(Ground.GRASS, argb(107, 146, 17)), // arrow zone and light squares of the start zone
        Floor(Ground.GRASS, argb(88, 120, 8)), // start zone and shadow of a wall
        Floor(Ground.GRASS, argb(72, 96, 8)), // dark squares of the start zone
        Floor(Ground.GRASS, argb(186, 202, 140)), // arrow
        Floor(Ground.PINK, argb(238, 181, 196)),
        Floor(Ground.PINK, argb(243, 214, 223)), // marks
        Floor(Ground.PINK, argb(155, 117, 128)), // shadow of a wall
        Floor(Ground.PINK, argb(160, 142, 146)), // shadow on the marks
    )

    /** The ground that has this color; null for white, which is on every kind, and for anything else. */
    fun groundOf(c: Int): Ground? = floors.firstOrNull { c.near(it.color, 36) }?.ground
    /** Never solid: snow marks, foam, the game's aiming arrow, the outline of the start zone. */
    fun isWhite(c: Int): Boolean = minOf(c.red, c.green, c.blue) >= 228
    fun isFloor(c: Int): Boolean = isWhite(c) || groundOf(c) != null
    /** The river, its lighter waves, and the shadow of a wall on it. */
    fun isWater(c: Int): Boolean = c.near(29, 165, 251, 60) || c.near(107, 204, 255, 50) || c.near(63, 191, 255, 30) ||
        c.near(19, 108, 164, 40)
    /** Light, between yellow and orange. */
    fun isSand(c: Int): Boolean = hue(c) in 28f..58f && saturation(c) in 0.15f..0.65f && brightness(c) > 0.7f
    fun isArrowGround(c: Int): Boolean = c.near(107, 146, 17, 30)
    fun isArrowGlyph(c: Int): Boolean = c.near(186, 202, 140, 45)
    fun isTurnPill(c: Int): Boolean = c.near(16, 128, 232, 50)
    /** White on that blue, or the edge of it. */
    fun isPillText(c: Int): Boolean = c.blue > 190 && c.green > 120 && abs(c.green - 120 - c.red * 0.53f) < 40
    fun isHole(c: Int): Boolean =
        maxOf(c.red, c.green, c.blue) < 90 &&
            maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) < 30
    fun isFlag(c: Int): Boolean = c.red > 170 && c.green < 100 && c.blue < 100
    fun isBallStar(c: Int): Boolean = hue(c) in 42f..66f && saturation(c) > 0.55f && brightness(c) > 0.7f
}
