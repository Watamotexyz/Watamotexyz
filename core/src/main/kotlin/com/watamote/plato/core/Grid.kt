package com.watamote.plato.core

import kotlin.math.abs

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

    /** The cells whose [distance] is at most [limit]; much faster for the small limits used here. */
    fun within(mask: BooleanArray, w: Int, h: Int, limit: Int) = unpack(grow(pack(mask, w, h), w, h, limit), w, h)

    fun dilate(mask: BooleanArray, w: Int, h: Int, radius: Int) = within(mask, w, h, radius * 3)

    fun erode(mask: BooleanArray, w: Int, h: Int, radius: Int) =
        unpack(shrink(pack(mask, w, h), w, h, radius * 3), w, h)

    fun close(mask: BooleanArray, w: Int, h: Int, radius: Int) =
        unpack(shrink(grow(pack(mask, w, h), w, h, radius * 3), w, h, radius * 3), w, h)

    fun open(mask: BooleanArray, w: Int, h: Int, radius: Int) =
        unpack(grow(shrink(pack(mask, w, h), w, h, radius * 3), w, h, radius * 3), w, h)

    // Masks packed 64 cells to a word, each row starting a new word.

    private fun stride(w: Int) = (w + 63) / 64

    private fun pack(mask: BooleanArray, w: Int, h: Int): LongArray {
        val stride = stride(w)
        val words = LongArray(stride * h)
        var i = 0
        for (y in 0 until h) for (k in 0 until stride) {
            var word = 0L
            for (bit in 0 until minOf(64, w - k * 64)) if (mask[i++]) word = word or (1L shl bit)
            words[y * stride + k] = word
        }
        return words
    }

    private fun unpack(words: LongArray, w: Int, h: Int): BooleanArray {
        val stride = stride(w)
        val mask = BooleanArray(w * h)
        for (y in 0 until h) for (k in 0 until stride) {
            var word = words[y * stride + k]
            if (word == 0L) continue
            for (x in k * 64 until minOf(w, k * 64 + 64)) {
                if (word and 1L != 0L) mask[y * w + x] = true
                word = word ushr 1
            }
        }
        return mask
    }

    private fun shrink(words: LongArray, w: Int, h: Int, limit: Int) = not(grow(not(words, w), w, h, limit), w)

    private fun not(words: LongArray, w: Int): LongArray {
        val stride = stride(w)
        val last = -1L ushr (stride * 64 - w)
        return LongArray(words.size) { words[it].inv() and if (it % stride == stride - 1) last else -1L }
    }

    private fun grow(words: LongArray, w: Int, h: Int, limit: Int): LongArray {
        val stride = stride(w)
        val out = LongArray(words.size)
        var wide = words
        // Row by row, the cells around one that is set: [reach] to each side, [dy] rows away.
        for (reach in 0..limit / 3) {
            if (reach > 0) wide = widen(wide, stride)
            for (dy in -limit / 3..limit / 3) {
                val far = abs(dy)
                fun chamfer(dx: Int) = 3 * maxOf(dx, far) + minOf(dx, far)
                if (chamfer(reach) > limit || chamfer(reach + 1) <= limit) continue
                for (i in maxOf(0, -dy) * stride until minOf(h, h - dy) * stride) out[i] = out[i] or wide[i + dy * stride]
            }
        }
        return out
    }

    /** One more cell on both sides. */
    private fun widen(words: LongArray, stride: Int) = LongArray(words.size) {
        val word = words[it]
        val before = if (it % stride > 0) words[it - 1] ushr 63 else 0L
        val after = if (it % stride < stride - 1) words[it + 1] shl 63 else 0L
        word or (word shl 1) or (word ushr 1) or before or after
    }

    fun blobs(mask: BooleanArray, w: Int, h: Int, minArea: Int = 1) = takeBlobs(pack(mask, w, h), w, h, minArea)

    /** The ones of [close], without the mask. */
    fun closedBlobs(mask: BooleanArray, w: Int, h: Int, radius: Int, minArea: Int) =
        takeBlobs(shrink(grow(pack(mask, w, h), w, h, radius * 3), w, h, radius * 3), w, h, minArea)

    /** The ones of [open], without the mask. */
    fun openBlobs(mask: BooleanArray, w: Int, h: Int, radius: Int, minArea: Int) =
        takeBlobs(grow(shrink(pack(mask, w, h), w, h, radius * 3), w, h, radius * 3), w, h, minArea)

    /** @param left loses each cell that is seen */
    private fun takeBlobs(left: LongArray, w: Int, h: Int, minArea: Int): List<Blob> {
        val stride = stride(w)
        // Rows and columns of the cells, 16 bits each.
        val queue = Buffer.ints(w * h)
        val out = ArrayList<Blob>()
        for (start in left.indices) while (left[start] != 0L) {
            val bit = java.lang.Long.numberOfTrailingZeros(left[start])
            left[start] = left[start] and (1L shl bit).inv()
            queue[0] = (start / stride shl 16) or (start % stride * 64 + bit)
            var head = 0
            var tail = 1
            var minX = w
            var minY = h
            var maxX = 0
            var maxY = 0
            var sumX = 0L
            var sumY = 0L
            while (head < tail) {
                val cell = queue[head++]
                val x = cell and 0xffff
                val y = cell ushr 16
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                sumX += x
                sumY += y
                val row = y * stride
                val at = row + (x shr 6)
                val own = 1L shl x
                if (x > 0) {
                    val k = row + (x - 1 shr 6)
                    val side = 1L shl x - 1
                    if (left[k] and side != 0L) {
                        left[k] = left[k] xor side
                        queue[tail++] = cell - 1
                    }
                }
                if (x < w - 1) {
                    val k = row + (x + 1 shr 6)
                    val side = 1L shl x + 1
                    if (left[k] and side != 0L) {
                        left[k] = left[k] xor side
                        queue[tail++] = cell + 1
                    }
                }
                if (y > 0 && left[at - stride] and own != 0L) {
                    left[at - stride] = left[at - stride] xor own
                    queue[tail++] = cell - (1 shl 16)
                }
                if (y < h - 1 && left[at + stride] and own != 0L) {
                    left[at + stride] = left[at + stride] xor own
                    queue[tail++] = cell + (1 shl 16)
                }
            }
            if (tail >= minArea) {
                val center = Pt(sumX.toFloat() / tail + 0.5f, sumY.toFloat() / tail + 0.5f)
                out.add(Blob(IntArray(tail) { (queue[it] ushr 16) * w + (queue[it] and 0xffff) }, minX, minY, maxX, maxY, center))
            }
        }
        return out
    }
}

/** Room to work in, kept from one time to the next: it is large, and what was in it does not matter. */
internal object Buffer {
    private val own = ThreadLocal<IntArray>()

    /** Until the same thread asks for it again. */
    fun ints(size: Int): IntArray = own.get()?.takeIf { it.size >= size } ?: IntArray(size).also { own.set(it) }
}
