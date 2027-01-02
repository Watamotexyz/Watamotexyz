package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.hypot

/**
 * The letters of a game of Wordbox.
 * @param tiles row by row, in capital letters; a tile can hold two of them
 * @param bonus the blue tile, or -1
 */
data class WordBoard(val columns: Int, val tiles: List<String>, val bonus: Int, val minLetters: Int, val language: WordLanguage?)

/** @param path the tiles to go through, in order */
class FoundWord(val text: String, val path: List<Int>, val points: Int, val isSure: Boolean) {
    override fun toString() = text
}

/** Which words the player wants first. */
enum class WordLength {
    /** Four letters at most, or as few as the game allows. */
    SHORT,
    /** Five or six letters. */
    MEDIUM,
    /** The longest ones. */
    LONG
}

/**
 * Finds the words, and in which order to play them: the round is too short for all of them.
 * @param done those that were played already
 */
class WordSolver(private val board: WordBoard, private val dictionary: WordDictionary, done: Set<String> = emptySet()) {
    private val n = board.columns
    private val found = HashMap<String, FoundWord>()
    private val left = ArrayList<FoundWord>()
    private val postponed = HashSet<FoundWord>()

    /** Those that were not played yet. */
    val words: List<FoundWord> get() = left

    init {
        val path = ArrayList<Int>()
        for (tile in board.tiles.indices) search(tile, dictionary.start, "", path)
        found.values.filterTo(left) { it.text !in done }
    }

    private fun search(tile: Int, from: Int, before: String, path: ArrayList<Int>) {
        var edge = 0
        var next = from
        for (letter in board.tiles[tile]) {
            edge = dictionary.follow(next, letter)
            if (edge == 0) return
            next = WordDictionary.next(edge)
        }
        val text = before + board.tiles[tile]
        path.add(tile)
        val end = WordDictionary.end(edge)
        if (end != 0 && text.length >= board.minLetters) {
            val word = FoundWord(text, path.toList(), points(text.length, board.bonus in path), end == 1)
            val known = found[text]
            if (known == null || word.points > known.points || word.points == known.points && effort(word.path) < effort(known.path)) found[text] = word
        }
        if (next != 0) for (other in board.tiles.indices) if (areNear(tile, other) && other !in path) search(other, next, text, path)
        path.removeAt(path.lastIndex)
    }

    private fun areNear(a: Int, b: Int) = a != b && abs(a % n - b % n) <= 1 && abs(a / n - b / n) <= 1

    private fun distance(a: Int, b: Int) = hypot((a % n - b % n).toFloat(), (a / n - b / n).toFloat())

    /** Seconds to follow a path with a finger. */
    private fun effort(path: List<Int>): Float {
        var time = 0.15f * path.size
        for (i in 1 until path.size) time += 0.05f * distance(path[i - 1], path[i])
        for (i in 2 until path.size) if (path[i] - path[i - 1] != path[i - 1] - path[i - 2]) time += 0.05f
        return time
    }

    /**
     * The word that brings the most for the time it takes.
     * @param after the last one that was played
     * @param length those that come first; the others follow when there are none left
     */
    fun next(after: FoundWord?, length: WordLength? = null): FoundWord? = left.minWithOrNull(
        // On the same tiles it would look like the same word, for the player and for [WordTrace].
        compareBy<FoundWord> { it in postponed }.thenBy { after != null && isAlike(it.path, after.path) }
            .thenBy { distance(it, length) }.thenByDescending { value(it, after) }
    )

    private fun isAlike(a: List<Int>, b: List<Int>) = a.containsAll(b) || b.containsAll(a)

    /** Points by second. */
    private fun value(word: FoundWord, after: FoundWord?): Float {
        val start = if (after == null) 0f else 0.08f * distance(after.path.last(), word.path.first())
        return word.points * (if (word.isSure) 1f else RARE) / (0.8f + start + effort(word.path))
    }

    /** How many letters away from what the player wants. */
    private fun distance(word: FoundWord, length: WordLength?) = when (length) {
        null -> 0
        WordLength.SHORT -> (word.text.length - maxOf(4, board.minLetters)).coerceAtLeast(0)
        WordLength.MEDIUM -> word.text.length.let { maxOf(5 - it, it - 6, 0) }
        WordLength.LONG -> -word.text.length
    }

    fun remove(word: FoundWord) {
        left.remove(word)
    }

    /** Keeps a word for the end, when there is nothing else. */
    fun postpone(word: FoundWord) {
        postponed.add(word)
    }

    /**
     * The words that may have been drawn by going through these tiles, if they were not played yet.
     * @param tiles the first ones are right, but those that were seen at the same time can be in another order
     */
    fun drawn(tiles: List<Int>): List<FoundWord> {
        if (tiles.size < 2) return emptyList()
        // The same word can also be written with other tiles.
        val text = tiles.joinToString("") { board.tiles[it] }
        left.firstOrNull { it.text == text }?.let { return listOf(it) }
        val all = tiles.toSet()
        return left.filter { it.path.size == all.size && it.path[0] == tiles[0] && all.containsAll(it.path) }
    }

    companion object {
        /** How often the game knows a word that only some lists have: nobody says which list it uses. */
        private const val RARE = 0.5f

        /** From the rules of Plato. */
        fun points(letters: Int, withBonus: Boolean) = (if (letters < 4) 1 else minOf(2 * letters - 2, 14)) + if (withBonus) 3 else 0
    }
}
