package com.watamote.plato.core

import java.util.stream.IntStream

/**
 * What both players know about one of the secret words.
 * @param candidates the words that it can be, the most likely ones first
 * @param chances how likely each one is, 1 in total
 * @param greens the places that are known, a bit for each, and [place] their letters
 * @param known see [SpellRules.known]
 * @param fits false when none of our words explains all the colors
 */
internal class Riddle(val words: SpellWords, val candidates: IntArray, val chances: FloatArray, val greens: Int, val place: Int, val known: Long, val tries: Int, val fits: Boolean = true) {
    /** The points that nobody has yet. */
    val left = SpellRules.left(greens, known)

    /** 1 for a word that is known, 0.1 for ten words that are as likely. */
    val sure = chances.fold(0f) { sum, it -> sum + it * it }

    /** After a guess that did not find the word; [same] are the numbers of the candidates that give these [colors]. */
    fun after(guess: Int, colors: Int, same: List<Int> = candidates.indices.filter { words.colors(guess, candidates[it]) == colors }): Riddle {
        val packed = words.letters[guess]
        val total = same.fold(0f) { sum, it -> sum + chances[it] }
        val now = greens or colors and 31
        val at = place or SpellRules.place(packed, colors and 31)
        return Riddle(
            words, IntArray(same.size) { candidates[same[it]] }, FloatArray(same.size) { chances[same[it]] / total },
            now, at, SpellRules.known(known, packed, colors, at, now), tries - 1
        )
    }

    companion object {
        /** @param rows guesses that may not be in our lists */
        fun of(words: SpellWords, rows: List<SpellRow>): Riddle {
            var greens = 0
            var place = 0
            var known = 0L
            val guesses = rows.map { SpellWords.pack(it.word)!! }
            for ((i, row) in rows.withIndex()) {
                greens = greens or row.colors and 31
                place = place or SpellRules.place(guesses[i], row.colors and 31)
                known = SpellRules.known(known, guesses[i], row.colors, place, greens)
            }
            // When no word fits, ours are not all those of the game: the closest ones then.
            val misses = IntArray(words.size) { word -> rows.indices.count { SpellRules.colors(guesses[it], words.letters[word]) != rows[it].colors } }
            val least = misses.min()
            val fit = (0 until words.size).filter { misses[it] == least }.sortedByDescending { words.weights[it] }
            val total = fit.fold(0f) { sum, it -> sum + words.weights[it] }
            return Riddle(words, fit.toIntArray(), FloatArray(fit.size) { words.weights[fit[it]] / total }, greens, place, known, SpellLayout.ROWS - rows.size, least == 0)
        }
    }
}

/**
 * What it is worth to play first in a word, when one can also play elsewhere.
 *
 * The four words are a sum of games: a guess brings points, and shows things to the other player, who can answer
 * there or play in another word. For each price in [PRICES], that one pays for a turn, this tells how many points
 * the player to move wins over the other one, as long as both only play where it is worth the price.
 *
 * Used by a single thread.
 */
internal class RiddleThinker(private val words: SpellWords) {
    private val levels = List(MAX_DEPTH) { Level() }

    private class Level {
        var words = IntArray(64)
        var chances = FloatArray(64)
        var colors = IntArray(64)
        val sums = FloatArray(SpellRules.COLORS)
        val counts = IntArray(SpellRules.COLORS)
        val starts = IntArray(SpellRules.COLORS)
        val seen = IntArray(SpellRules.OUTCOMES)
        val value = FloatArray(PRICES.size)
        val best = FloatArray(PRICES.size)

        fun grow(n: Int) {
            if (words.size >= n) return
            words = IntArray(n * 2)
            chances = FloatArray(n * 2)
            colors = IntArray(n * 2)
        }
    }

    fun value(r: Riddle): FloatArray {
        val top = levels[0]
        top.grow(r.candidates.size)
        r.candidates.copyInto(top.words)
        r.chances.copyInto(top.chances)
        return value(0, 0, r.candidates.size, 1f, r.greens, r.place, r.known, r.left, r.tries).copyOf()
    }

    private fun value(depth: Int, from: Int, to: Int, total: Float, greens: Int, place: Int, known: Long, left: Int, tries: Int): FloatArray {
        val level = levels[depth]
        val best = level.best
        val n = to - from
        if (n == 1) {
            for (i in best.indices) best[i] = left - PRICES[i]
            return best
        }
        best.fill(Float.NEGATIVE_INFINITY)
        // The most likely words come first.
        val width = if (depth == 0) 12 else if (n <= 40) 6 else 4
        for (c in from until minOf(to, from + width)) {
            guess(depth, from, to, total, level.words[c], greens, place, known, left, tries)
            for (i in best.indices) if (level.value[i] > best[i]) best[i] = level.value[i]
        }
        return best
    }

    /** Puts the words with the same colors next to each other in the next level; returns how many colors there are. */
    private fun sort(depth: Int, from: Int, to: Int, word: Int): Int {
        val level = levels[depth]
        val next = levels[depth + 1]
        next.grow(to - from)
        var different = 0
        for (i in from until to) {
            val c = words.colors(word, level.words[i])
            level.colors[i] = c
            if (level.counts[c]++ == 0) level.seen[different++] = c
        }
        var at = 0
        for (k in 0 until different) {
            val c = level.seen[k]
            level.starts[c] = at
            at += level.counts[c]
            level.counts[c] = 0
            level.sums[c] = 0f
        }
        for (i in from until to) {
            val c = level.colors[i]
            val j = level.starts[c] + level.counts[c]++
            next.words[j] = level.words[i]
            next.chances[j] = level.chances[i]
            level.sums[c] += level.chances[i]
        }
        return different
    }

    /** Puts in the level's value what a guess brings, less what it then opens to the other player. */
    private fun guess(depth: Int, from: Int, to: Int, total: Float, word: Int, greens: Int, place: Int, known: Long, left: Int, tries: Int) {
        val level = levels[depth]
        val out = level.value
        val guess = words.letters[word]
        val different = sort(depth, from, to, word)
        for (i in out.indices) out[i] = -PRICES[i]
        for (k in 0 until different) {
            val c = level.seen[k]
            val start = level.starts[c]
            val count = level.counts[c]
            level.counts[c] = 0
            val sum = level.sums[c]
            val chance = sum / total
            if (c == SpellRules.FOUND) {
                for (i in out.indices) out[i] += chance * left
                continue
            }
            val nowGreens = greens or c and 31
            val nowPlace = place or SpellRules.place(guess, c and 31)
            val nowKnown = SpellRules.known(known, guess, c, nowPlace, nowGreens)
            val rest = SpellRules.left(nowGreens, nowKnown)
            for (i in out.indices) out[i] += chance * (left - rest)
            if (tries == 1) continue
            if (depth + 2 >= MAX_DEPTH) {
                val sure = sure(levels[depth + 1], start, count, sum)
                for (i in out.indices) out[i] -= chance * maxOf(0f, expected(sure, rest, i))
            } else {
                val theirs = value(depth + 1, start, start + count, sum, nowGreens, nowPlace, nowKnown, rest, tries - 1)
                for (i in out.indices) out[i] -= chance * maxOf(0f, theirs[i])
            }
        }
    }

    private fun sure(level: Level, start: Int, count: Int, sum: Float): Float {
        var sure = 0f
        for (j in start until start + count) sure += level.chances[j] * level.chances[j]
        return sure / (sum * sum)
    }

    /**
     * The chance to win for the player to move when this is the last word, where a draw is half of it.
     * @param lead their points, less those of the other player
     */
    fun finish(r: Riddle, lead: Int): Float {
        val top = levels[0]
        top.grow(r.candidates.size)
        r.candidates.copyInto(top.words)
        r.chances.copyInto(top.chances)
        return finish(0, 0, r.candidates.size, 1f, r.greens, r.place, r.known, r.left, r.tries, lead)
    }

    private fun finish(depth: Int, from: Int, to: Int, total: Float, greens: Int, place: Int, known: Long, left: Int, tries: Int, lead: Int): Float {
        if (tries == 0 || lead > left || lead < -left) return result(lead)
        val level = levels[depth]
        val n = to - from
        if (n == 1) return result(lead + left)
        if (depth + 1 >= MAX_DEPTH) return 0.5f
        var best = 0f
        val width = if (depth == 0) 12 else if (n <= 40) 6 else 4
        for (g in from until minOf(to, from + width)) {
            val word = level.words[g]
            val guess = words.letters[word]
            val different = sort(depth, from, to, word)
            var win = 0f
            for (k in 0 until different) {
                val c = level.seen[k]
                val start = level.starts[c]
                val count = level.counts[c]
                level.counts[c] = 0
                val chance = level.sums[c] / total
                if (c == SpellRules.FOUND) {
                    win += chance * result(lead + left)
                    continue
                }
                val nowGreens = greens or c and 31
                val nowPlace = place or SpellRules.place(guess, c and 31)
                val nowKnown = SpellRules.known(known, guess, c, nowPlace, nowGreens)
                val rest = SpellRules.left(nowGreens, nowKnown)
                win += chance * (1 - finish(depth + 1, start, start + count, level.sums[c], nowGreens, nowPlace, nowKnown, rest, tries - 1, -(lead + left - rest)))
            }
            best = maxOf(best, win)
        }
        return best
    }

    private fun result(lead: Int) = if (lead > 0) 1f else if (lead < 0) 0f else 0.5f

    companion object {
        val PRICES = floatArrayOf(-20f, -10f, 0f, 10f, 20f, 30f, 45f, 60f)
        private const val MAX_DEPTH = 7

        /** The value and the price, in thousandths of the points left, for each price and each of [STEPS]: averages of this search. */
        private val TYPICAL = arrayOf(
            intArrayOf(-55, 10, 75, 130, 165, 190, 225, 245), intArrayOf(-44, 24, 92, 150, 192, 225, 267, 292),
            intArrayOf(-28, 42, 112, 173, 218, 259, 310, 340), intArrayOf(28, 99, 170, 233, 284, 335, 395, 425),
            intArrayOf(99, 172, 246, 307, 364, 416, 473, 498), intArrayOf(140, 214, 289, 362, 435, 500, 567, 594),
            intArrayOf(130, 216, 304, 392, 479, 566, 631, 644), intArrayOf(517, 562, 607, 651, 696, 737, 773, 785),
            intArrayOf(739, 763, 788, 812, 835, 859, 880, 886), intArrayOf(909, 917, 925, 933, 940, 948, 955, 957),
            intArrayOf(1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000)
        )
        private val STEPS = floatArrayOf(0f, 0.05f, 0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.75f, 0.9f, 1f)

        /**
         * What [value] should be, without searching.
         * @param sure see [Riddle.sure]
         */
        fun expected(sure: Float, left: Int, price: Int): Float {
            var k = 1
            while (k < STEPS.size - 1 && sure > STEPS[k]) k++
            val part = (sure - STEPS[k - 1]) / (STEPS[k] - STEPS[k - 1])
            return (TYPICAL[k - 1][price] * (1 - part) + TYPICAL[k][price] * part) * left / 1000 - PRICES[price]
        }
    }
}

/**
 * A word, for someone who only looks at the points.
 * @param curve what it is worth to play first there, for each of [RiddleThinker.PRICES]
 */
internal class Spot(val curve: FloatArray) {
    /** The price of a turn from which nobody plays there. */
    val heat: Float

    init {
        val prices = RiddleThinker.PRICES
        val last = prices.size - 1
        val i = curve.indices.lastOrNull { curve[it] >= 0 }
        heat = when (i) {
            null -> prices[0] + curve[0]
            last -> prices[last] + curve[last]
            else -> prices[i] + (prices[i + 1] - prices[i]) * curve[i] / (curve[i] - curve[i + 1])
        }
    }
}

/**
 * A guess that could be made, and what can come out of it.
 * @param chances of each outcome
 * @param points that each one brings
 * @param next what the word becomes then; null when it is over
 * @param found how likely it is to be the secret word
 */
internal class RiddleGuess(val word: Int, val chances: FloatArray, val points: IntArray, val next: Array<Spot?>, val found: Float) {
    val expected = chances.indices.sumOf { chances[it].toDouble() * points[it] }.toFloat()

    fun value(price: Int): Float {
        var sum = expected - RiddleThinker.PRICES[price]
        for (i in chances.indices) next[i]?.let { sum -= chances[i] * maxOf(0f, it.curve[price]) }
        return sum
    }
}

/** The best guesses for a word, whatever happens with the others. */
internal class RiddleStudy(val riddle: Riddle, val spot: Spot, val guesses: List<RiddleGuess>)

/** Makes the [RiddleStudy] of a word, with all the cores. */
internal class RiddleStudent(private val words: SpellWords) {
    private val thinkers = ThreadLocal.withInitial { RiddleThinker(words) }
    /** The words that are worth trying even when they cannot be the answer. */
    private val common = (0 until words.size).filter { words.weights[it] > 0.02f }

    /** @param banned words that the game refuses */
    fun study(r: Riddle, banned: Set<Int>): RiddleStudy {
        // The least likely words only matter when there is nothing else.
        var count = 0
        var total = 0f
        while (count < r.candidates.size && (total < 0.97f || count < 20)) total += r.chances[count++]
        val likely = r.candidates.filter { it !in banned }
        // Nothing to learn any more: the words that it can be are enough.
        val pool = if (count <= 2 && likely.isNotEmpty()) likely.take(count) else (common + likely.take(100)).distinct().filter { it !in banned }
        val scores = FloatArray(pool.size)
        parallel((pool.size + CHUNK - 1) / CHUNK) { part ->
            val rating = Rating(r, count, (count + SAMPLE - 1) / SAMPLE)
            for (i in part * CHUNK until minOf(pool.size, (part + 1) * CHUNK)) scores[i] = rating.of(pool[i])
        }
        val best = pool.indices.sortedByDescending { scores[it] }.take(WIDTH).map { pool[it] }
        val chosen = (best + likely.take(LIKELY)).distinct()
        val guesses = arrayOfNulls<RiddleGuess>(chosen.size)
        parallel(chosen.size) { guesses[it] = guess(r, chosen[it]) }
        val all = guesses.map { it!! }
        return RiddleStudy(r, Spot(FloatArray(RiddleThinker.PRICES.size) { price -> all.maxOf { it.value(price) } }), all)
    }

    private inline fun parallel(n: Int, crossinline task: (Int) -> Unit) = IntStream.range(0, n).parallel().forEach { task(it) }

    /**
     * The chance to win after each guess of a study, when it is about the last word.
     * @return null when that would take too long
     */
    fun finish(study: RiddleStudy, lead: Int): FloatArray? {
        val r = study.riddle
        if (r.candidates.size > EXACT) return null
        val wins = FloatArray(study.guesses.size)
        parallel(wins.size) { i ->
            val word = study.guesses[i].word
            val outcomes = r.candidates.indices.groupBy { words.colors(word, r.candidates[it]) }
            for ((colors, same) in outcomes) {
                val chance = same.fold(0f) { sum, it -> sum + r.chances[it] }
                val after = if (colors == SpellRules.FOUND) null else r.after(word, colors, same)
                val now = lead + r.left - (after?.left ?: 0)
                wins[i] += chance * if (after == null) (if (now > 0) 1f else if (now < 0) 0f else 0.5f) else 1 - thinkers.get()!!.finish(after, -now)
            }
        }
        return wins
    }

    /** A quick idea of how good a guess is, from one in [step] of the [count] most likely words. */
    private inner class Rating(private val r: Riddle, private val count: Int, private val step: Int) {
        private val sums = FloatArray(SpellRules.COLORS)
        private val squares = FloatArray(SpellRules.COLORS)
        private val seen = IntArray(SpellRules.OUTCOMES)

        fun of(word: Int): Float {
            var different = 0
            var i = 0
            while (i < count) {
                val c = words.colors(word, r.candidates[i])
                val chance = r.chances[i]
                i += step
                if (sums[c] == 0f) seen[different++] = c
                sums[c] += chance
                squares[c] += chance * chance
            }
            val guess = words.letters[word]
            var value = 0f
            for (k in 0 until different) {
                val c = seen[k]
                val sum = sums[c]
                val sure = squares[c] / (sum * sum)
                sums[c] = 0f
                squares[c] = 0f
                if (c == SpellRules.FOUND) {
                    value += sum * r.left
                    continue
                }
                val greens = r.greens or c and 31
                val place = r.place or SpellRules.place(guess, c and 31)
                val left = SpellRules.left(greens, SpellRules.known(r.known, guess, c, place, greens))
                value += sum * (r.left - left)
                if (r.tries > 1) value -= sum * maxOf(0f, RiddleThinker.expected(sure, left, USUAL_PRICE))
            }
            return value
        }
    }

    private fun guess(r: Riddle, word: Int): RiddleGuess {
        val outcomes = r.candidates.indices.groupBy { words.colors(word, r.candidates[it]) }.entries.toList()
        val chances = FloatArray(outcomes.size) { k -> outcomes[k].value.fold(0f) { sum, it -> sum + r.chances[it] } }
        val points = IntArray(outcomes.size)
        val next = arrayOfNulls<Spot>(outcomes.size)
        var found = 0f
        for ((k, outcome) in outcomes.withIndex()) {
            if (outcome.key == SpellRules.FOUND) {
                points[k] = r.left
                found = chances[k]
                continue
            }
            val after = r.after(word, outcome.key, outcome.value)
            points[k] = r.left - after.left
            if (after.tries == 0) continue
            val curve = if (after.candidates.size <= EXACT) thinkers.get()!!.value(after)
            else FloatArray(RiddleThinker.PRICES.size) { RiddleThinker.expected(after.sure, after.left, it) }
            next[k] = Spot(curve)
        }
        return RiddleGuess(word, chances, points, next, found)
    }

    private companion object {
        const val CHUNK = 64
        /** Enough words to compare the guesses a first time. */
        const val SAMPLE = 200
        /** How many guesses are studied: the best ones, and the most likely ones. */
        const val WIDTH = 12
        const val LIKELY = 6
        /** The next guesses are worked out when there are not more words than that. */
        const val EXACT = 60
        /** In [RiddleThinker.PRICES]: what a turn is worth most of the time. */
        const val USUAL_PRICE = 3
    }
}
