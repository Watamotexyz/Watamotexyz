package com.watamote.plato.core

import kotlin.math.abs

/** A number written on the screen, where [area] is in pixels of the image it was read in. */
internal class Written(val value: Int, val isMoney: Boolean, val area: Area)

/** How much of a pixel is covered by letters, from 0 to 1. */
internal fun interface Shade {
    fun of(color: Int): Float
}

/** Finds numbers and amounts of money, such as "$1,050", in what is written on the screen. */
internal object NumberReader {
    /**
     * @param digit height of a digit
     * @param font ten digits, and maybe [OpenSans.DOLLAR]
     * @return from left to right
     */
    fun read(f: Frame, area: Area, digit: Float, font: List<FloatArray>, ink: Shade): List<Written> {
        val a = Area(
            area.left.coerceIn(0, f.width), area.top.coerceIn(0, f.height), area.right.coerceIn(0, f.width), area.bottom.coerceIn(0, f.height)
        )
        if (a.width < 4 || a.height < 4) return emptyList()
        val covered = FloatArray(a.width * a.height)
        var n = 0
        for (y in a.top until a.bottom) for (i in y * f.width + a.left until y * f.width + a.right) covered[n++] = ink.of(f.pixels[i])
        val text = Ink(a.width, a.height, covered)
        // What goes on after the right edge is not a digit any more.
        val tall = text.shapes.filter { it.height > 0.75f * digit && it.height < 1.4f * digit && it.width < 1.1f * digit && it.x1 < a.width }.sortedBy { it.x0 }
        val small = text.shapes.filter { it.height > 0.15f * digit && it.height < 0.5f * digit }
        // The thinnest digit is 1.
        for (s in tall) if (s.width > 0.24f * s.height) text.recognize(s, font)

        val found = ArrayList<Written>()
        val used = HashSet<Ink.Shape>()
        for (first in tall) {
            if (!used.add(first)) continue
            val run = arrayListOf(first)
            val groups = arrayListOf(1)
            while (true) {
                val last = run.last()
                val (next, comma) = tall.firstNotNullOfOrNull { s -> follows(last, s, digit, small)?.let { s to it } } ?: break
                if (next.character == OpenSans.DOLLAR || isParenthesis(next, last)) break
                run.add(next)
                used.add(next)
                if (comma) groups.add(1) else groups[groups.lastIndex]++
            }
            number(run, groups)?.let { (value, isMoney) ->
                val bottom = run.last().y1
                found.add(Written(value, isMoney, Area(a.left + first.x0, a.top + first.y0, a.left + run.last().x1, a.top + bottom)))
            }
        }
        return found
    }

    /** Whether [b] comes right after [a] in a number, and there is a comma between them; null when it does not. */
    private fun follows(a: Ink.Shape, b: Ink.Shape, digit: Float, small: List<Ink.Shape>): Boolean? {
        val gap = b.x0 - a.x1
        if (b.x0 <= a.x0 || gap < -1.5f || gap > 0.95f * digit) return null
        // "$" is a bit higher and lower than digits, ")" goes much lower.
        if (abs(a.y1 - b.y1) > 0.15f * digit || abs(a.y0 - b.y0) > 0.2f * digit) return null
        val comma = small.any { it.x0 >= a.x1 - 2 && it.x1 <= b.x0 + 2 && it.y0 > a.y1 - 0.4f * digit && it.width < 0.4f * digit }
        // All digits take the same room, and 1 fills only the half of it.
        val room = if (a.character == 1 || b.character == 1) 0.6f else 0.4f
        return if (comma) true else if (gap < room * digit) false else null
    }

    /** In a blurred image it does not always go clearly lower than the digits. */
    private fun isParenthesis(s: Ink.Shape, digit: Ink.Shape) = s.character < 0 && s.width < 0.4f * s.height && s.height > 1.08f * digit.height

    private fun number(run: List<Ink.Shape>, groups: List<Int>): Pair<Int, Boolean>? {
        val isMoney = run[0].character == OpenSans.DOLLAR
        val digits = if (isMoney) run.drop(1) else run
        if (digits.isEmpty() || digits.size > 7 || digits.any { it.character !in 0..9 }) return null
        val first = groups[0] - if (isMoney) 1 else 0
        if (groups.size > 1 && (first !in 1..3 || groups.drop(1).any { it != 3 })) return null
        return digits.fold(0) { sum, s -> sum * 10 + s.character } to isMoney
    }
}
