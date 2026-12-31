package com.watamote.plato.core

/** An ARGB image at analysis resolution. All detector coordinates are in this space. */
class Frame(val width: Int, val height: Int, val pixels: IntArray) {
    companion object {
        /** Width every screen is reduced to; detector sizes are tuned for it. */
        const val WORK_WIDTH = 360

        /** Area-averaged downscale of a full-screen ARGB buffer. */
        fun downscale(src: IntArray, srcW: Int, srcH: Int): Frame {
            val scale = srcW.toFloat() / WORK_WIDTH
            val h = (srcH / scale).toInt()
            val out = IntArray(WORK_WIDTH * h)
            val xs = IntArray(WORK_WIDTH + 1) { (it * scale).toInt().coerceAtMost(srcW) }
            for (y in 0 until h) {
                val y0 = (y * scale).toInt()
                val y1 = maxOf(y0 + 1, ((y + 1) * scale).toInt()).coerceAtMost(srcH)
                for (x in 0 until WORK_WIDTH) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var n = 0
                    for (sy in y0 until y1) {
                        for (sx in xs[x] until maxOf(xs[x] + 1, xs[x + 1])) {
                            val c = src[sy * srcW + sx]
                            r += c.red
                            g += c.green
                            b += c.blue
                            n++
                        }
                    }
                    out[y * WORK_WIDTH + x] = argb(r / n, g / n, b / n)
                }
            }
            return Frame(WORK_WIDTH, h, out)
        }
    }
}

data class Pt(val x: Float, val y: Float)
