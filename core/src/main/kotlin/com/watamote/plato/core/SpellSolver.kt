package com.watamote.plato.core

import kotlin.math.ln

/** The rules, on words whose letters are packed as in [SpellWords.letters]. Colors: a bit for each green place, then for each yellow one. */
internal object SpellRules {
    const val GREENS = 31
    const val FOUND = 31
    const val COLORS = 1024
    /** As many results as a guess can have. */
    const val OUTCOMES = 243
    /** All the points of a word. */
    const val POINTS = 95

    /** What a guess shows. A letter is colored as many times as the secret word has it, the well placed ones first. */
    fun colors(guess: Int, secret: Int): Int {
        val apart = guess xor secret
        var greens = 0
        for (i in 0 until 5) if (apart ushr 5 * i and 31 == 0) greens = greens or (1 shl i)
        var free = greens xor 31
        var others = 0
        for (i in 0 until 5) if (free ushr i and 1 != 0) others = others or (1 shl (secret ushr 5 * i and 31))
        var yellows = 0
        for (i in 0 until 5) {
            if (greens ushr i and 1 != 0) continue
            val letter = guess ushr 5 * i and 31
            if (others ushr letter and 1 == 0) continue
            for (j in 0 until 5) if (free ushr j and 1 != 0 && secret ushr 5 * j and 31 == letter) {
                free = free xor (1 shl j)
                yellows = yellows or (1 shl i)
                break
            }
        }
        return yellows shl 5 or greens
    }

    /**
     * How many times each letter is known to be in the word after a guess: two bits for each letter.
     * @param place the letters of the places in [greens], those of the guess included
     */
    fun known(known: Long, guess: Int, colors: Int, place: Int, greens: Int): Long {
        val colored = colors ushr 5 or colors and 31
        var after = known
        for (i in 0 until 5) {
            if (colored ushr i and 1 == 0) continue
            val letter = guess ushr 5 * i and 31
            var shown = 0
            var placed = 0
            for (j in 0 until 5) {
                if (colored ushr j and 1 != 0 && guess ushr 5 * j and 31 == letter) shown++
                if (greens ushr j and 1 != 0 && place ushr 5 * j and 31 == letter) placed++
            }
            val count = maxOf(shown, placed).coerceAtMost(3).toLong()
            if (count > after ushr 2 * letter and 3) after = after and (3L shl 2 * letter).inv() or (count shl 2 * letter)
        }
        return after
    }

    /** The letters of these places, and nothing in the others. */
    fun place(word: Int, greens: Int): Int {
        var mask = 0
        for (i in 0 until 5) if (greens ushr i and 1 != 0) mask = mask or (31 shl 5 * i)
        return word and mask
    }

    /** What is left to win in a word that is not found, once this is known: [POINTS] at the start, 20 when all the letters are. */
    fun left(greens: Int, known: Long): Int {
        var letters = 0
        for (i in 0 until 27) letters += (known ushr 2 * i and 3).toInt()
        return POINTS - 10 * Integer.bitCount(greens) - 5 * letters
    }
}

/**
 * Something to play.
 * @param points that it should bring
 * @param chance to be the secret word
 * @param ahead how many points ahead I should be at the end
 */
class SpellAdvice(val grid: Int, val word: String, val points: Float, val chance: Float, val ahead: Float)

/**
 * Chooses the grid and the word.
 *
 * Each guess brings points, and shows the same things to both players: it is not about finding the words quickly,
 * but about leaving nothing easy to the other one. [RiddleStudent] works out the best guesses for each word, then
 * this compares them with what the other player can do next in the four words.
 */
class SpellSolver private constructor(private val words: SpellWords) {
    private val student = RiddleStudent(words)
    private val studies = HashMap<List<SpellRow>, RiddleStudy>()
    private var banned: Set<Int> = emptySet()

    private fun study(rows: List<SpellRow>) = studies.getOrPut(rows) {
        student.study(Riddle.of(words, rows), banned + rows.map { words.find(it.word) })
    }

    /** The first guess of a game takes the longest. */
    @Synchronized
    fun warmUp() {
        study(emptyList())
    }

    /**
     * @param grids the guesses made in each one
     * @param lead my points, less those of the other player
     * @param refused words that the game does not know
     * @return the best one first, and none when the game is over
     */
    @Synchronized
    fun advise(grids: List<List<SpellRow>>, lead: Int, refused: Set<String>): List<SpellAdvice> {
        val now = refused.map(words::find).toSet()
        if (now != banned || studies.size > MOST_STUDIES) studies.clear()
        banned = now
        val open = grids.map { if (SpellGrid.isClosed(it)) null else study(it) }
        // Two grids with the same guesses are the same.
        val choices = open.indices.filter { open[it] != null && open.indexOf(open[it]) == it }
            .flatMap { i -> open[i]!!.guesses.map { Choice(i, it, lead + ahead(open, i, it)) } }
        // For the last word, it is possible to know who wins.
        val wins = open.filterNotNull().singleOrNull()?.let { student.finish(it, lead) }
        val best = if (wins == null) choices.sortedByDescending { it.ahead }
        else choices.indices.sortedWith(compareByDescending<Int> { wins[it] }.thenByDescending { choices[it].guess.expected }).map { choices[it] }
        return best.map { SpellAdvice(it.grid, words.text(it.guess.word), it.guess.expected, it.guess.found, it.ahead) }
            .distinctBy { it.word }.take(MOST_ADVICES)
    }

    private class Choice(val grid: Int, val guess: RiddleGuess, val ahead: Float)

    /** The points that a guess brings, less those that the other player can take more than me after it. */
    private fun ahead(open: List<RiddleStudy?>, grid: Int, guess: RiddleGuess): Float {
        val others = open.indices.filter { it != grid }.mapNotNull { open[it]?.spot?.heat }.sortedDescending()
        var sum = guess.expected
        for ((i, spot) in guess.next.withIndex()) sum -= guess.chances[i] * worth(others, spot?.heat)
        return sum
    }

    /** For the player to move: they take what is hot, then the other one takes the next. Measured on many games. */
    private fun worth(others: List<Float>, heat: Float?): Float {
        val first = maxOf(others.getOrNull(0) ?: 0f, heat ?: 0f)
        val second = if (heat == null) others.getOrNull(1) else others.getOrNull(0)?.let { a -> others.getOrNull(1)?.let { b -> minOf(a, maxOf(b, heat)) } ?: minOf(a, heat) }
        return 0.9f * first - 0.3f * (second ?: 0f)
    }

    companion object {
        private const val MOST_ADVICES = 12
        private const val MOST_STUDIES = 200

        private val loaded = HashMap<SpellLanguage, SpellSolver>()

        @Synchronized
        fun of(language: SpellLanguage) = loaded.getOrPut(language) { SpellSolver(SpellWords.of(language)) }

        /**
         * Which language it is.
         * @param usual the one to choose when nothing tells
         */
        fun language(grids: List<List<SpellRow>>, keyboard: SpellKeyboard?, usual: SpellLanguage): SpellLanguage {
            val rows = grids.flatten()
            return SpellLanguage.entries.maxByOrNull { language ->
                val words = SpellWords.of(language)
                var sum = if (language == usual) 3.0 else 0.0
                if (keyboard != null) sum += when (keyboard.language) {
                    language -> 6.0
                    null -> if (language == SpellLanguage.FRENCH) 0.0 else 3.0
                    else -> 0.0
                }
                for (row in rows) sum += words.find(row.word).let { if (it < 0) -6.0 else maxOf(-4.0, ln(words.weights[it].toDouble())) }
                // Some word must explain all the colors of a grid.
                for (grid in grids) if (grid.isNotEmpty() && !Riddle.of(words, grid).fits) sum -= 8
                sum
            }!!
        }
    }
}
