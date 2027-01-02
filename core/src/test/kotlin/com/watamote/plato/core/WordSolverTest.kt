package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WordSolverTest {
    private val french = WordDictionary.of(WordLanguage.FRENCH)
    private val english = WordDictionary.of(WordLanguage.ENGLISH)
    private val puttis = WordBoard(4, "H U N I G J T Z S D P T C I H U".split(" "), 0, 4, WordLanguage.FRENCH)
    private val timeline = WordBoard(5, "O C R E N O O O E IN I V L L T R Q C M E A R T I S".split(" "), 16, 3, WordLanguage.ENGLISH)

    @Test
    fun knowsTheWordsOfEachLanguage() {
        for (word in listOf("MAISON", "ETE", "OEUF", "MANGEAIENT", "CHEVAUX")) assertEquals(word, 1, french.find(word))
        for (word in listOf("HOUSE", "THE", "QUICKLY", "RUNNING")) assertEquals(word, 1, english.find(word))
        assertEquals(0, french.find("KITCHEN"))
        assertEquals(0, english.find("MAISO"))
        assertEquals(0, english.find("QU"))
    }

    @Test
    fun countsThePointsLikeTheGame() {
        assertEquals(listOf(1, 6, 8, 10, 12, 14, 14), (3..9).map { WordSolver.points(it, false) })
        assertEquals(4, WordSolver.points(3, true))
    }

    @Test
    fun findsWhatPlayersFound() {
        val words = WordSolver(puttis, french).words
        assertEquals(setOf("UNIT", "PICS", "TUPI", "PUTTI"), words.filter { it.isSure }.map { it.text }.toSet())
    }

    @Test
    fun pathsSpellTheWords() {
        for ((board, dictionary) in listOf(puttis to french, timeline to english)) {
            val words = WordSolver(board, dictionary).words
            assertEquals(words.size, words.map { it.text }.toSet().size)
            for (word in words) {
                assertEquals(word.text, word.path.joinToString("") { board.tiles[it] })
                assertEquals(word.path.size, word.path.toSet().size)
                assertTrue(word.text.length >= board.minLetters)
                assertEquals(WordSolver.points(word.text.length, board.bonus in word.path), word.points)
                for ((a, b) in word.path.zipWithNext()) {
                    assertTrue(abs(a % board.columns - b % board.columns) <= 1 && abs(a / board.columns - b / board.columns) <= 1)
                }
            }
        }
        assertNotNull(WordSolver(timeline, english).words.find { it.text == "TIMELINE" })
    }

    @Test
    fun givesEachWordOnce() {
        val solver = WordSolver(timeline, english)
        val count = solver.words.size
        val played = ArrayList<FoundWord>()
        while (true) played.add((solver.next(played.lastOrNull()) ?: break).also(solver::remove))
        assertEquals(count, played.map { it.text }.toSet().size)
        // The long ones first: half of the points in a quarter of the words.
        assertTrue(played.take(count / 4).sumOf { it.points } * 2 > played.sumOf { it.points } * 0.8)
    }

    @Test
    fun startsWithTheLengthThatIsWanted() {
        fun lengths(length: WordLength): List<Int> {
            val solver = WordSolver(timeline, english)
            val played = ArrayList<FoundWord>()
            while (true) played.add((solver.next(played.lastOrNull(), length) ?: break).also(solver::remove))
            return played.map { it.text.length }
        }
        val all = WordSolver(timeline, english).words.map { it.text.length }
        for ((length, wanted) in listOf(WordLength.SHORT to 3..4, WordLength.MEDIUM to 5..6)) {
            val played = lengths(length)
            assertEquals(all.sorted(), played.sorted())
            assertTrue(played.take(all.count { it in wanted }).all { it in wanted })
        }
        assertEquals(all.sortedDescending(), lengths(WordLength.LONG))
    }

    @Test
    fun recognizesWhatWasDrawn() {
        val solver = WordSolver(puttis, french)
        assertEquals("UNIT", solver.drawn(listOf(1, 2, 3, 6)).single().text)
        assertTrue(solver.drawn(listOf(1, 2, 3)).isEmpty())
        val word = solver.next(null)!!
        solver.postpone(word)
        assertFalse(solver.next(null) == word)
        solver.remove(word)
        assertTrue(solver.drawn(word.path).isEmpty())
    }
}
