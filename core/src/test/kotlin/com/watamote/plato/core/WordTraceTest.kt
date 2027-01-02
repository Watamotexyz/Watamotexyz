package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WordTraceTest {
    private var clock = 1000L
    private fun WordTrace.see(lit: List<Int>, path: List<Int>) = see(lit, path, clock.also { clock += 60 })

    private val boards = listOf(
        WordBoard(5, "O C R E N O O O E IN I V L L T R Q C M E A R T I S".split(" "), 16, 3, WordLanguage.ENGLISH),
        WordBoard(4, "H U N I G J T Z S D P T C I H U".split(" "), 0, 3, WordLanguage.FRENCH)
    )

    /**
     * Plays as quickly as possible what is shown, with a finger that takes [tileMs] for each tile, on a game where
     * tiles stay lit for [fade] after that, and shine once more when [shines].
     * @param pace between two images
     * @return the words that were drawn, and how many were shown but skipped
     */
    private fun play(board: WordBoard, length: WordLength?, tileMs: Int, pace: Int, fade: Int, shines: Boolean, random: Random): Pair<List<String>, Int> {
        val solver = WordSolver(board, WordDictionary.of(board.language!!))
        val trace = WordTrace(board.columns)
        var word = solver.next(null, length)
        /** What is lit: a tile, from when to when. */
        val lit = ArrayList<Triple<Int, Int, Int>>()
        val drawn = ArrayList<String>()
        var skipped = 0
        var time = 0
        /** The finger starts once the player has seen the word. */
        var start = 300
        var end = 0
        var doing: FoundWord? = null
        while (time < 90_000 && word != null) {
            if (doing == null && time >= start) {
                val now = word
                doing = now
                end = start + (now.path.size - 1) * tileMs + tileMs / 2
                now.path.forEachIndexed { i, tile -> lit.add(Triple(tile, start + i * tileMs, end + fade)) }
                if (shines) now.path.forEach { lit.add(Triple(it, end + fade + 60, end + fade + 260)) }
            }
            val now = lit.filter { time >= it.second && time < it.third }.map { it.first }.distinct().sorted()
            lit.removeAll { it.third < time - 1000 }
            val before = word
            when (trace.see(now, word.path, time.toLong())) {
                null -> Unit
                WordTrace.End.PLAYED, WordTrace.End.ALMOST -> { solver.remove(word); word = solver.next(word, length) }
                WordTrace.End.OTHER -> {
                    solver.drawn(trace.last).forEach { solver.remove(it) }
                    if (word !in solver.words) word = solver.next(word, length)
                }
            }
            if (word != before && before !== doing && before.text != drawn.lastOrNull()) skipped++
            if (doing != null && time >= end) {
                drawn.add(doing.text)
                doing = null
                // The next word is there already, or the player waits for it.
                start = time + 300 + random.nextInt(200)
            }
            if (doing == null && word?.text == drawn.lastOrNull()) start = maxOf(start, time + 200)
            time += pace + random.nextInt(8)
        }
        return drawn to skipped
    }

    @Test
    fun neverAsksForTheSameWordTwice() {
        val random = Random(4)
        for (board in boards) WordSolver(board, WordDictionary.of(board.language!!)).words.size.let { all -> for (length in listOf(null) + WordLength.entries) for (tileMs in listOf(60, 90, 200)) for (pace in listOf(25, 60)) {
            for (fade in listOf(0, 120, 400)) for (shines in listOf(false, true)) {
                val (words, skipped) = play(board, length, tileMs, pace, fade, shines, random)
                val what = "${board.columns}, $length, $tileMs ms by tile, image every $pace ms, lit for $fade ms, shines $shines"
                assertEquals("$what: ${words.groupBy { it }.filter { it.value.size > 1 }.keys}", words.size, words.toSet().size)
                assertTrue("$what: $skipped skipped of ${words.size}", skipped <= words.size / 20)
                assertTrue("$what: ${words.size}", words.size >= minOf(25, all - 1))
            }
        } }
    }

    @Test
    fun saysItBeforeTheFingerLeaves() {
        val trace = WordTrace(5)
        val path = listOf(1, 2, 3)
        assertEquals(null, trace.see(listOf(1), path))
        assertEquals(null, trace.see(listOf(1, 2), path))
        assertEquals(WordTrace.End.PLAYED, trace.see(listOf(1, 2, 3), path))
        // Still there, for the next word.
        assertEquals(null, trace.see(listOf(1, 2, 3), listOf(2, 3, 8)))
        assertEquals(null, trace.see(emptyList(), listOf(2, 3, 8)))
    }

    @Test
    fun aFalseStartChangesNothing() {
        val trace = WordTrace(5)
        val path = listOf(1, 2, 3, 4, 9)
        trace.see(listOf(1), path)
        assertEquals(WordTrace.End.OTHER, trace.see(emptyList(), path))
        assertEquals(listOf(1), trace.last)
        // The end was too quick.
        trace.see(listOf(1, 2, 3), path)
        assertEquals(WordTrace.End.ALMOST, trace.see(emptyList(), path))
    }

    @Test
    fun knowsWhatTheUserFoundAlone() {
        val solver = WordSolver(boards[0], WordDictionary.of(WordLanguage.ENGLISH))
        val trace = WordTrace(5)
        val word = solver.words.first { it.text == "TIMELINE" }
        for (i in 1..word.path.size) trace.see(word.path.take(i).sorted(), listOf(0, 1, 2))
        assertEquals(WordTrace.End.OTHER, trace.see(emptyList(), listOf(0, 1, 2)))
        assertEquals("TIMELINE", solver.drawn(trace.last).single().text)
    }

    @Test
    fun remembersTheRound() {
        val memory = WordMemory()
        val board = boards[0]
        memory.start(board)
        memory.add("TIMELINE")
        // One letter that is read in another way is not another round.
        val odd = board.copy(tiles = board.tiles.mapIndexed { i, t -> if (i == 4) "M" else t })
        assertFalse(memory.isNew(odd))
        memory.start(odd)
        assertTrue(WordSolver(board, WordDictionary.of(WordLanguage.ENGLISH), memory.words).words.none { it.text == "TIMELINE" })
        assertTrue(memory.isNew(board.copy(tiles = board.tiles.reversed())))
        memory.start(board.copy(tiles = board.tiles.reversed()))
        assertTrue(memory.words.isEmpty())
    }
}
