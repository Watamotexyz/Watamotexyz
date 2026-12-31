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

/** Colors measured on real Plato mini golf screenshots (winter map pack). */
internal object Palette {
    /** Brick walls, identical on every map seen so far. */
    fun isBrick(c: Int): Boolean =
        c.red in 150..240 && c.green in 85..165 && c.blue <= 95 &&
            c.red - c.green in 48..110 && c.green - c.blue >= 38

    private val floor = arrayOf(
        intArrayOf(196, 227, 245), // ice
        intArrayOf(133, 184, 21),  // grass
        intArrayOf(107, 146, 17),  // arrow zone and light checker
        intArrayOf(88, 120, 8),    // checker and wall shadow on grass
        intArrayOf(72, 96, 8),     // dark checker
        intArrayOf(128, 148, 159), // wall shadow on ice
        intArrayOf(238, 181, 196), // pink strip
        intArrayOf(243, 214, 223), // marks on the pink strip
        intArrayOf(186, 202, 140), // arrow glyph
        intArrayOf(106, 123, 131), // start zone on ice
        intArrayOf(157, 184, 196), // start zone on ice, light squares
    )

    /** White is never solid: snow marks, the game's aiming arrow, start zone outline. */
    fun isFloor(c: Int): Boolean =
        minOf(c.red, c.green, c.blue) >= 228 || floor.any { c.near(it[0], it[1], it[2], 36) }
    fun isWater(c: Int): Boolean = c.near(29, 165, 251, 60)
    fun isArrowGround(c: Int): Boolean = c.near(107, 146, 17, 30)
    fun isArrowGlyph(c: Int): Boolean = c.near(186, 202, 140, 45)
    fun isTurnPill(c: Int): Boolean = c.near(16, 128, 232, 50)
    fun isHole(c: Int): Boolean =
        maxOf(c.red, c.green, c.blue) < 90 &&
            maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) < 30
    fun isFlag(c: Int): Boolean = c.red > 170 && c.green < 100 && c.blue < 100
    fun isBallStar(c: Int): Boolean = hue(c) in 42f..66f && saturation(c) > 0.55f && brightness(c) > 0.7f
}
