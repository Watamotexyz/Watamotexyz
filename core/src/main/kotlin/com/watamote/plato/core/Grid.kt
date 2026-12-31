package com.watamote.plato.core

/** A 4-connected region of a mask, with its bounding box and centroid. */
class Blob(
    val pixels: IntArray,
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
    val center: Pt
) {
    val area get() = pixels.size
    val width get() = maxX - minX + 1
    val height get() = maxY - minY + 1
    val fill get() = area.toFloat() / (width * height)
}

/** Morphology on row-major binary masks. */
object Grid {
    /** Chamfer 3-4 distance (about 3x Euclidean) from each cell to the nearest set cell. */
    fun distance(mask: BooleanArray, w: Int, h: Int): IntArray {
        val d = IntArray(w * h) { if (mask[it]) 0 else 1 shl 29 }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            var v = d[i]
            if (x > 0) v = minOf(v, d[i - 1] + 3)
            if (y > 0) {
                v = minOf(v, d[i - w] + 3)
                if (x > 0) v = minOf(v, d[i - w - 1] + 4)
                if (x < w - 1) v = minOf(v, d[i - w + 1] + 4)
            }
            d[i] = v
        }
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
            val i = y * w + x
            var v = d[i]
            if (x < w - 1) v = minOf(v, d[i + 1] + 3)
            if (y < h - 1) {
                v = minOf(v, d[i + w] + 3)
                if (x > 0) v = minOf(v, d[i + w - 1] + 4)
                if (x < w - 1) v = minOf(v, d[i + w + 1] + 4)
            }
            d[i] = v
        }
        return d
    }

    fun dilate(mask: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val d = distance(mask, w, h)
        return BooleanArray(w * h) { d[it] <= radius * 3 }
    }

    fun erode(mask: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val d = distance(BooleanArray(w * h) { !mask[it] }, w, h)
        return BooleanArray(w * h) { d[it] > radius * 3 }
    }

    fun close(mask: BooleanArray, w: Int, h: Int, radius: Int) =
        erode(dilate(mask, w, h, radius), w, h, radius)

    fun open(mask: BooleanArray, w: Int, h: Int, radius: Int) =
        dilate(erode(mask, w, h, radius), w, h, radius)

    fun blobs(mask: BooleanArray, w: Int, h: Int, minArea: Int = 1): List<Blob> {
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val out = ArrayList<Blob>()
        for (start in 0 until w * h) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var minX = w
            var minY = h
            var maxX = 0
            var maxY = 0
            var sumX = 0L
            var sumY = 0L
            fun visit(j: Int) {
                if (mask[j] && !seen[j]) {
                    seen[j] = true
                    queue[tail++] = j
                }
            }
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                sumX += x
                sumY += y
                if (x > 0) visit(i - 1)
                if (x < w - 1) visit(i + 1)
                if (y > 0) visit(i - w)
                if (y < h - 1) visit(i + w)
            }
            if (tail >= minArea) {
                val center = Pt(sumX.toFloat() / tail + 0.5f, sumY.toFloat() / tail + 0.5f)
                out.add(Blob(queue.copyOf(tail), minX, minY, maxX, maxY, center))
            }
        }
        return out
    }
}
