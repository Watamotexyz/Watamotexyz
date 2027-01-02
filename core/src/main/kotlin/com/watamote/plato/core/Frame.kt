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
        val rows = Rows(a) { row, line -> System.arraycopy(src, row * width, line, 0, width) }
        return Frame(a.width, a.height, IntArray(a.width * a.height).also { out -> for (y in 0 until a.height) rows.make(y, out, y * a.width) })
    }

    /** Gives the rows of [onScreen]. */
    internal fun interface Reader {
        /** Writes one at the start of an array. */
        fun read(row: Int, line: IntArray)
    }

    /** Makes the rows of an area one by one. */
    internal inner class Rows(private val a: Area, private val reader: Reader) {
        private val screen = onScreen(a)
        private val line = IntArray(screen.width)
        // Red and blue are added up in the same number, which has room for both.
        private val redBlue = IntArray(a.width)
        private val green = IntArray(a.width)

        /** The rows of [onScreen] that the one at [y] is made of: this one, and those before [end]. */
        fun start(y: Int) = rows[a.top + y] - screen.top
        fun end(y: Int) = maxOf(start(y) + 1, rows[a.top + y + 1] - screen.top)

        /** Writes the one at [y] into [out], from the index [at] on. */
        fun make(y: Int, out: IntArray, at: Int) {
            val from = start(y)
            val to = end(y)
            redBlue.fill(0)
            green.fill(0)
            for (row in from until to) {
                reader.read(row, line)
                addUp(line, a.left, screen.left, redBlue, green)
            }
            finish(redBlue, green, a.left, to - from, out, at)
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
 *
 * Most of the time very little changes from one image to the next. So only some rows are compared with
 * the last image, and what is around those that differ is worked on.
 * @param clock in nanoseconds
 */
class Screen(width: Int, height: Int, private val clock: () -> Long = System::nanoTime) {
    val reduction = Reduction(width, height)
    private var image: IntBuffer? = null
    private var stride = 0
    private var number = 0L
    private var shownAt = 0L

    private inner class Part(val area: Area, val isSharp: Boolean) {
        private val place = reduction.onScreen(area)
        private val width = if (isSharp) place.width else area.width
        private val height = if (isSharp) place.height else area.height
        private val raw = IntArray(place.width)
        private val line = IntArray(width)
        private val reduced = if (isSharp) null else reduction.Rows(area, ::read)
        /** Every [STEP]th row, as Android gives it. */
        private val some = (place.height + STEP - 1) / STEP
        private val sample = IntArray(some * place.width)
        /** Which of them have changed, with two more on each side. */
        private val isOther = BooleanArray(some + 4)

        var frame: Frame? = null
            private set
        var usedAt = 0L
        /** The [number] of the last image that it was compared with, and of the last one that was read as a whole. */
        private var seen = -1L
        private var whole = -1L
        private var looks = 0

        fun look(): Frame? {
            if (seen == number) {
                // Something very thin can hide between the rows: there is time for it when nothing moves.
                if (whole != number && clock() - shownAt > SETTLED_NS) update(true)
                return frame
            }
            seen = number
            val hasChanged = compare()
            val isWhole = frame == null || ++looks % EVERYTHING == 0
            if (hasChanged || isWhole) update(isWhole)
            return frame
        }

        private fun read(row: Int, into: IntArray) {
            val from = image!!
            from.position((place.top + row) * stride + place.left)
            from.get(into, 0, place.width)
        }

        /** Whether some of the rows are not as in the last image. */
        private fun compare(): Boolean {
            var any = false
            isOther.fill(false)
            for (k in 0 until some) {
                read(k * STEP, raw)
                val at = k * place.width
                if (isSame(raw, sample, at)) continue
                System.arraycopy(raw, 0, sample, at, place.width)
                isOther[k + 2] = true
                any = true
            }
            return any
        }

        /** Something may have changed between these rows. */
        private fun mayDiffer(from: Int, end: Int): Boolean {
            for (k in from / STEP..(end - 1) / STEP) if (isOther[k + 1] || isOther[k + 2] || isOther[k + 3] || k + 4 < isOther.size && isOther[k + 4]) return true
            return false
        }

        private fun update(isWhole: Boolean) {
            if (isWhole) whole = number
            val old = frame?.pixels
            // Nobody keeps the large ones: see [grabSharp].
            var new = if (isSharp) old else null
            var hasChanged = false
            for (y in 0 until height) {
                if (!isWhole && !(if (reduced == null) mayDiffer(y, y + 1) else mayDiffer(reduced.start(y), reduced.end(y)))) continue
                if (reduced == null) read(y, line) else reduced.make(y, line, 0)
                for (i in line.indices) line[i] = line[i].let { c -> (c and OTHERS) or (c and 0xff shl 16) or (c ushr 16 and 0xff) }
                val at = y * width
                if (old != null && isSame(line, old, at)) continue
                if (new == null) new = old?.copyOf() ?: IntArray(width * height)
                System.arraycopy(line, 0, new, at, width)
                hasChanged = true
            }
            if (hasChanged || old == null) frame = Frame(width, height, new ?: IntArray(width * height))
        }

        private fun isSame(line: IntArray, all: IntArray, at: Int): Boolean {
            for (i in line.indices) if (line[i] != all[at + i]) return false
            return true
        }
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
        shownAt = clock()
    }

    /** A part of the screen, reduced. */
    fun grab(area: Area) = look(area, isSharp = false)

    /**
     * The same with every pixel of the screen, to read small text. Once something has changed there, this
     * [Frame] is over: the next one is written in its place.
     */
    fun grabSharp(area: Area) = look(area, isSharp = true)

    private fun look(area: Area, isSharp: Boolean): Frame? {
        if (image == null) return null
        val part = parts.firstOrNull { it.isSharp == isSharp && it.area == area } ?: Part(area, isSharp).also {
            if (parts.size == PARTS) parts.remove(parts.minByOrNull { old -> old.usedAt })
            parts.add(it)
        }
        part.usedAt = ++uses
        return part.look()
    }

    private companion object {
        /** What is neither red nor blue. */
        const val OTHERS = 0xff00ff00.toInt()
        /** Enough for all that a game looks at each time. */
        const val PARTS = 10
        /** Nothing that matters is as thin as that. */
        const val STEP = 4
        /** One time out of so many, everything is read. */
        const val EVERYTHING = 12
        /** An image that stays so long is read as a whole. */
        const val SETTLED_NS = 90_000_000L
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
