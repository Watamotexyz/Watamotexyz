package com.watamote.plato.core

import java.nio.IntBuffer

/** An ARGB image at analysis resolution. All detector coordinates are in this space. */
class Frame(val width: Int, val height: Int, val pixels: IntArray) {
    companion object {
        /** Width every screen is reduced to; detector sizes are tuned for it. */
        const val WORK_WIDTH = 360

        /** Area-averaged downscale of a full-screen ARGB buffer. */
        fun downscale(src: IntArray, srcW: Int, srcH: Int): Frame =
            Reduction(srcW, srcH).run { reduce(src, Area(0, 0, width, height)) }
    }
}

/** Pixels of a [Frame] from ([left], [top]) included to ([right], [bottom]) excluded. */
data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** How a screen becomes a [Frame]: each pixel is the average of the ones it covers. */
class Reduction(screenWidth: Int, screenHeight: Int) {
    private val scale = screenWidth.toFloat() / Frame.WORK_WIDTH
    val width = Frame.WORK_WIDTH
    val height = (screenHeight / scale).toInt()
    private val columns = IntArray(width + 1) { (it * scale).toInt().coerceAtMost(screenWidth) }
    private val rows = IntArray(height + 1) { (it * scale).toInt().coerceAtMost(screenHeight) }

    /** Everything within [radius] of a point, as far as the screen goes. */
    fun around(center: Pt, radius: Float) = Area(
        (center.x - radius).toInt().coerceIn(0, width - 1), (center.y - radius).toInt().coerceIn(0, height - 1),
        (center.x + radius).toInt().coerceIn(1, width), (center.y + radius).toInt().coerceIn(1, height)
    )

    /** The part of the screen that [reduce] needs for an area. */
    fun onScreen(a: Area) = Area(columns[a.left], rows[a.top], columns[a.right], rows[a.bottom])

    /** @param src ARGB pixels of [onScreen], row by row */
    fun reduce(src: IntArray, a: Area): Frame {
        val width = onScreen(a).width
        return Frame(a.width, a.height, IntArray(a.width * a.height).also { out -> reduce(a, out) { row, line -> System.arraycopy(src, row * width, line, 0, width) } })
    }

    /** @param read writes a row of [onScreen] at the start of an array */
    internal inline fun reduce(a: Area, out: IntArray, read: (row: Int, line: IntArray) -> Unit) {
        val screen = onScreen(a)
        val line = IntArray(screen.width)
        // Red and blue are added up in the same number, which has room for both.
        val redBlue = IntArray(a.width)
        val green = IntArray(a.width)
        for (y in 0 until a.height) {
            val y0 = rows[a.top + y] - screen.top
            val y1 = maxOf(y0 + 1, rows[a.top + y + 1] - screen.top)
            redBlue.fill(0)
            green.fill(0)
            for (row in y0 until y1) {
                read(row, line)
                addUp(line, a.left, screen.left, redBlue, green)
            }
            finish(redBlue, green, a.left, y1 - y0, out, y * a.width)
        }
    }

    private fun addUp(line: IntArray, first: Int, left: Int, redBlue: IntArray, green: IntArray) {
        if (scale == 2f) {
            var at = 0
            for (x in redBlue.indices) {
                val a = line[at]
                val b = line[at + 1]
                redBlue[x] += (a and 0xff00ff) + (b and 0xff00ff)
                green[x] += (a ushr 8 and 0xff) + (b ushr 8 and 0xff)
                at += 2
            }
            return
        }
        for (x in redBlue.indices) {
            val from = columns[first + x] - left
            var both = 0
            var middle = 0
            for (at in from until maxOf(from + 1, columns[first + x + 1] - left)) {
                val c = line[at]
                both += c and 0xff00ff
                middle += c ushr 8 and 0xff
            }
            redBlue[x] += both
            green[x] += middle
        }
    }

    private fun finish(redBlue: IntArray, green: IntArray, first: Int, rows: Int, out: IntArray, start: Int) {
        if (scale == 2f) {
            for (x in redBlue.indices) out[start + x] = OPAQUE or (redBlue[x] ushr 2 and 0xff00ff) or (green[x] ushr 2 shl 8)
            return
        }
        for (x in redBlue.indices) {
            val n = rows * maxOf(1, columns[first + x + 1] - columns[first + x])
            out[start + x] = argb((redBlue[x] ushr 16) / n, green[x] / n, (redBlue[x] and 0xffff) / n)
        }
    }

    private companion object {
        const val OPAQUE = 0xff shl 24
    }
}

/**
 * The latest image of the screen. Each part of it is only read when it is needed, and as long as
 * nothing changes there it stays the same [Frame]: what was found in it is still true, see [Memo].
 */
class Screen(width: Int, height: Int) {
    val reduction = Reduction(width, height)
    private var image: IntBuffer? = null
    private var stride = 0
    private var number = 0L

    private class Part(val area: Area, val isSharp: Boolean) {
        var frame: Frame? = null
        /** The [number] of the last image that it was compared with, and of the last time it was useful. */
        var number = -1L
        var usedAt = 0L
        /** As large as [frame], to write the next one. */
        var spare: IntArray? = null
    }

    private val parts = ArrayList<Part>()
    private var uses = 0L

    /**
     * @param pixels as Android gives them: red, green, blue, then how opaque it is. It is read later.
     * @param stride how many pixels there are from a row to the next one
     */
    fun show(pixels: IntBuffer?, stride: Int) {
        image = pixels
        this.stride = stride
        number++
    }

    /** A part of the screen, reduced. */
    fun grab(area: Area) = look(area, isSharp = false)

    /** The same with every pixel of the screen, to read small text. */
    fun grabSharp(area: Area) = look(area, isSharp = true)

    private fun look(area: Area, isSharp: Boolean): Frame? {
        val from = image ?: return null
        val part = parts.firstOrNull { it.isSharp == isSharp && it.area == area } ?: Part(area, isSharp).also {
            if (parts.size == PARTS) parts.remove(parts.minByOrNull { old -> old.usedAt })
            parts.add(it)
        }
        part.usedAt = ++uses
        if (part.number == number) return part.frame
        part.number = number

        val place = reduction.onScreen(area)
        val width = if (isSharp) place.width else area.width
        val height = if (isSharp) place.height else area.height
        val pixels = part.spare ?: IntArray(width * height)
        fun read(row: Int, into: IntArray, at: Int) {
            from.position((place.top + row) * stride + place.left)
            from.get(into, at, place.width)
        }
        if (isSharp) for (row in 0 until height) read(row, pixels, row * width) else reduction.reduce(area, pixels) { row, line -> read(row, line, 0) }
        for (i in pixels.indices) pixels[i] = pixels[i].let { c -> (c and OTHERS) or (c and 0xff shl 16) or (c ushr 16 and 0xff) }

        if (part.frame?.pixels?.contentEquals(pixels) == true) part.spare = pixels
        else {
            part.frame = Frame(width, height, pixels)
            part.spare = null
        }
        return part.frame
    }

    private companion object {
        /** What is neither red nor blue. */
        const val OTHERS = 0xff00ff00.toInt()
        /** Enough for all that a game looks at each time. */
        const val PARTS = 6
    }
}

/** The last answer, for as long as the question stays the same. */
class Memo<T> {
    private var question: List<Any?>? = null
    private var answer: T? = null

    fun of(vararg about: Any?, work: () -> T): T {
        val asked = about.asList()
        if (asked != question) {
            answer = work()
            question = asked
        }
        @Suppress("UNCHECKED_CAST")
        return answer as T
    }
}

data class Pt(val x: Float, val y: Float)

/** The closest pixel. */
internal fun Frame.at(x: Int, y: Int) = pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]

/** Adds the color at a point between pixels to three numbers of [sum], the first one at index [at]. */
internal fun Frame.blend(x: Float, y: Float, sum: FloatArray, at: Int) {
    val left = (x - 0.5f).toInt()
    val top = (y - 0.5f).toInt()
    val fx = x - 0.5f - left
    val fy = y - 0.5f - top
    for (corner in 0..3) {
        val c = at(left + corner % 2, top + corner / 2)
        val w = (if (corner % 2 == 0) 1 - fx else fx) * (if (corner / 2 == 0) 1 - fy else fy)
        sum[at] += w * c.red
        sum[at + 1] += w * c.green
        sum[at + 2] += w * c.blue
    }
}
