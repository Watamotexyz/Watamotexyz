package com.watamote.plato.core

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
class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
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
        val screen = onScreen(a)
        val out = IntArray(a.width * a.height)
        for (y in 0 until a.height) {
            val y0 = rows[a.top + y] - screen.top
            val y1 = maxOf(y0 + 1, rows[a.top + y + 1] - screen.top)
            for (x in 0 until a.width) {
                val x0 = columns[a.left + x] - screen.left
                val x1 = maxOf(x0 + 1, columns[a.left + x + 1] - screen.left)
                var r = 0
                var g = 0
                var b = 0
                for (sy in y0 until y1) for (sx in x0 until x1) {
                    val c = src[sy * screen.width + sx]
                    r += c.red
                    g += c.green
                    b += c.blue
                }
                val n = (y1 - y0) * (x1 - x0)
                out[y * a.width + x] = argb(r / n, g / n, b / n)
            }
        }
        return Frame(a.width, a.height, out)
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
