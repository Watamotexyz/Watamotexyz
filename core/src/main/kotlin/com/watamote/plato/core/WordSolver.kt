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

/** Finds the words, and in which order to play them: the round is too short for all of them. */
class WordSolver(private val board: WordBoard, private val dictionary: WordDictionary) {
    private val n = board.columns
    private val found = HashMap<String, FoundWord>()
    private val left = ArrayList<FoundWord>()
    private val postponed = HashSet<FoundWord>()

    /** Those that were not played yet. */
    val words: List<FoundWord> get() = left

    init {
        val path = ArrayList<Int>()
        for (tile in board.tiles.indices) search(tile, dictionary.start, "", path)
        left.addAll(found.values)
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

    /** The word that brings the most for the time it takes. [after] is the last one that was played. */
    fun next(after: FoundWord?): FoundWord? = left.maxByOrNull { word ->
        val start = if (after == null) 0f else 0.08f * distance(after.path.last(), word.path.first())
        word.points * (if (word in postponed) 0.001f else if (word.isSure) 1f else RARE) / (0.8f + start + effort(word.path))
    }

    fun remove(word: FoundWord) {
        left.remove(word)
    }

    /** Keeps a word for the end, when there is nothing else. */
    fun postpone(word: FoundWord) {
        postponed.add(word)
    }

    /** The word that was drawn by going through these tiles, if it was not played yet. */
    fun drawn(tiles: List<Int>): FoundWord? {
        if (tiles.isEmpty()) return null
        val all = tiles.toSet()
        val word = left.filter { it.path.size == all.size && it.path[0] == tiles[0] && all.containsAll(it.path) }
        return word.firstOrNull { it.path == tiles } ?: word.singleOrNull()
    }

    companion object {
        /** How often the game knows a word that only some lists have: nobody says which list it uses. */
        private const val RARE = 0.5f

        /** From the rules of Plato. */
        fun points(letters: Int, withBonus: Boolean) = (if (letters < 4) 1 else minOf(2 * letters - 2, 14)) + if (withBonus) 3 else 0
    }
}
