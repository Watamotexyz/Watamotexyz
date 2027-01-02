package com.watamote.plato.core

import java.util.zip.InflaterInputStream
import kotlin.math.abs

/**
 * Says how good a quiet position is, in hundredths of a man. Nobody wrote what is good: each way to put men
 * on eight squares close to each other has a value, learnt from games of this program against itself.
 * @param weights two for each [Parts]: when all the pieces are there, and when nothing is left
 */
internal class DraughtsJudge(private val rules: DraughtsRules, private val weights: ShortArray) {
    private val parts = Parts.of(rules)
    private val squares = rules.squares
    private val all = 2 * rules.men

    /** For the one who plays. */
    fun worth(myMen: Long, myKings: Long, theirMen: Long, theirKings: Long, isMine: Boolean): Int {
        val w = weights
        var early = 0
        var late = 0
        val codes = parts.codes
        val shifts = parts.shifts
        val ends = parts.ends
        var i = 0
        var base = 0
        for (end in ends) {
            var code = base
            while (i < end) {
                val shift = shifts[i]
                code += codes[i * 256 + (myMen ushr shift).toInt().and(255)] + 2 * codes[i * 256 + (theirMen ushr shift).toInt().and(255)]
                i++
            }
            early += w[2 * code]
            late += w[2 * code + 1]
            base += Parts.CODES
        }
        each(myKings) { early += w[2 * (base + it)]; late += w[2 * (base + it) + 1] }
        each(theirKings) { early -= w[2 * (base + squares - 1 - it)]; late -= w[2 * (base + squares - 1 - it) + 1] }
        val men = base + squares
        val lead = java.lang.Long.bitCount(myMen) - java.lang.Long.bitCount(theirMen)
        early += lead * w[2 * men]
        late += lead * w[2 * men + 1]
        val sign = if (isMine) 1 else -1
        early += sign * w[2 * men + 2]
        late += sign * w[2 * men + 3]
        val left = java.lang.Long.bitCount(myMen or myKings or theirMen or theirKings)
        var score = (early * left + late * (all - left)) / all
        if (left <= 8 && abs(score) >= LEAD && (myKings != 0L && score > 0 || theirKings != 0L && score < 0)) {
            // Every exchange brings the victory closer, and so does coming closer.
            score += (if (score > 0) 1 else -1) * (5 * (8 - left) - distance(myMen or myKings, theirMen or theirKings))
        }
        return sign * score
    }

    /** How far from each other they are. */
    private fun distance(mine: Long, theirs: Long): Int {
        var far = 0
        var pairs = 0
        each(mine) { a -> each(theirs) { b ->
            far += maxOf(abs(rules.row(a) - rules.row(b)), abs(rules.column(a) - rules.column(b)))
            pairs++
        } }
        return if (pairs == 0) 0 else 2 * far / pairs
    }

    private inline fun each(bits: Long, action: (Int) -> Unit) {
        var left = bits
        while (left != 0L) {
            action(java.lang.Long.numberOfTrailingZeros(left))
            left = left and left - 1
        }
    }

    /** The groups of eight squares that are looked at. */
    class Parts private constructor(rules: DraughtsRules) {
        val groups: List<IntArray> = ArrayList<IntArray>().apply {
            val n = rules.half
            fun add(rows: IntRange, columns: IntRange) = add(rows.flatMap { r -> columns.map { r * n + it } }.toIntArray())
            if (n == 4) for (r in 0..rules.size - 2) add(r..r + 1, 0..3)
            for (r in 0..rules.size - 4 step if (n == 4) 2 else 1) for (c in 0..n - 2) add(r..r + 3, c..c + 1)
        }
        val count = groups.size
        /** The bytes of the board that each group is in, one group after the other. */
        private val bytes = groups.map { g -> g.map { it / 8 }.distinct() }
        val shifts = bytes.flatten().map { 8 * it }.toIntArray()
        val ends = IntArray(count) { p -> (0..p).sumOf { bytes[it].size } }
        /** For each of these bytes, what the pieces there add to the code of the group. */
        val codes = IntArray(shifts.size * 256).also { codes ->
            var i = 0
            for ((p, group) in groups.withIndex()) for (k in bytes[p]) for (b in 0 until 256) {
                var code = 0
                var digit = 1
                for (s in group) {
                    if (s / 8 == k && b shr s % 8 and 1 == 1) code += digit
                    digit *= 3
                }
                codes[i++] = code
            }
        }

        /** The place in the weights of what is on the squares of this group. */
        fun code(p: Int, myMen: Long, theirMen: Long): Int {
            var code = p * CODES
            for (i in (if (p == 0) 0 else ends[p - 1]) until ends[p]) {
                code += codes[i * 256 + (myMen ushr shifts[i] and 255).toInt()] + 2 * codes[i * 256 + (theirMen ushr shifts[i] and 255).toInt()]
            }
            return code
        }

        /** Codes, then the squares of the kings, then the number of men and whose turn it is. */
        val size = count * CODES + rules.squares + 2

        companion object {
            /** Three to the power of eight. */
            const val CODES = 6561
            private val all = DraughtsRules.values().map { rules -> lazy { Parts(rules) } }
            fun of(rules: DraughtsRules) = all[rules.ordinal].value
        }
    }

    companion object {
        /** In the endings, more than the values of a better place. */
        private const val LEAD = 60

        private val judges = DraughtsRules.values().map { rules -> lazy { DraughtsJudge(rules, read(rules)) } }
        fun of(rules: DraughtsRules) = judges[rules.ordinal].value

        private fun read(rules: DraughtsRules): ShortArray {
            val weights = ShortArray(2 * Parts.of(rules).size)
            val stream = DraughtsJudge::class.java.getResourceAsStream("/draughts/${rules.name.lowercase()}.bin") ?: return simple(rules)
            val bytes = InflaterInputStream(stream).use { it.readBytes() }
            for (i in weights.indices) weights[i] = (bytes[2 * i].toInt() shl 8 or (bytes[2 * i + 1].toInt() and 255)).toShort()
            return weights
        }

        /** Only the number of pieces, and men that go forward. */
        fun simple(rules: DraughtsRules): ShortArray {
            val parts = Parts.of(rules)
            val weights = ShortArray(2 * parts.size)
            val times = IntArray(rules.squares)
            for (g in parts.groups) for (s in g) times[s]++
            for ((p, g) in parts.groups.withIndex()) for (code in 0 until Parts.CODES) {
                var left = code
                var worth = 0f
                for (s in g) {
                    if (left % 3 == 1) worth += 2f * (rules.size - 1 - rules.row(s)) / times[s]
                    if (left % 3 == 2) worth -= 2f * rules.row(s) / times[s]
                    left /= 3
                }
                for (k in 0..1) weights[2 * (p * Parts.CODES + code) + k] = Math.round(worth).toShort()
            }
            val base = 2 * parts.count * Parts.CODES
            for (s in 0 until rules.squares) for (k in 0..1) weights[base + 2 * s + k] = if (rules.isInternational) 300 else 135
            for (k in 0..1) weights[base + 2 * rules.squares + k] = 100
            for (k in 0..1) weights[base + 2 * rules.squares + 2 + k] = 3
            return weights
        }
    }
}
