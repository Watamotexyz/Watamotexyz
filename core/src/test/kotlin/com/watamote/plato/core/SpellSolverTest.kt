package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SpellSolverTest {
    private fun pack(word: String) = SpellWords.pack(word)!!

    private fun row(guess: String, secret: String) = SpellRow(guess, SpellRules.colors(pack(guess), pack(secret)))

    private fun show(guess: String, secret: String) = SpellRules.colors(pack(guess), pack(secret)).let { c ->
        String(CharArray(5) { if (c ushr it and 1 != 0) 'V' else if (c ushr it and 32 != 0) 'j' else '.' })
    }

    /** What is left to win after these guesses. */
    private fun left(words: SpellWords, rows: List<SpellRow>) = if (SpellGrid.isClosed(rows) && rows.last().colors == SpellRules.FOUND) 0 else Riddle.of(words, rows).left

    /** The points of each guess, one after the other. */
    private fun points(secret: String, vararg guesses: String): List<Int> {
        val words = SpellWords.of(SpellLanguage.FRENCH)
        val rows = guesses.map { row(it, secret) }
        val left = (0..rows.size).map { left(words, rows.take(it)) }
        return left.zipWithNext { a, b -> a - b }
    }

    @Test
    fun colorsRepeatedLettersOnce() {
        assertEquals(".j...", show("POULE", "MAGOT").replace('V', '?'))
        assertEquals("VVVVV", show("POULE", "POULE"))
        // Only as many as in the secret word, the well placed ones first.
        assertEquals("..V..", show("ELLES", "BALAI").replace('j', '?'))
        assertEquals("j.j..", show("EBENE", "PELER"))
        assertEquals("jj...", show("ALLEE", "LUNDA"))
        for (language in SpellLanguage.entries) {
            val words = SpellWords.of(language)
            for (a in 0 until words.size step 97) for (b in 0 until words.size step 61) {
                assertEquals(SpellRules.colors(words.letters[a], words.letters[b]), words.colors(a, b))
            }
        }
    }

    @Test
    fun countsThePoints() {
        // Those of real games.
        assertEquals(25, points("LOGER", "POULE").single())
        assertEquals(5, points("MAGOT".replace('A', 'E'), "AVOIR").single())
        // A new letter, then its place; the same things again bring nothing.
        assertEquals(listOf(5, 10, 0), points("TABLE", "AVION", "PANNE".replace('E', 'O'), "MANGO"))
        // A letter that is there twice brings its points twice.
        assertEquals(listOf(15, 80), points("ELEVE", "ESSOR", "ELEVE"))
        val random = Random(1)
        for (language in SpellLanguage.entries) {
            val words = SpellWords.of(language)
            repeat(200) {
                val secret = words.text(random.nextInt(words.size))
                val rows = List(5) { row(words.text(random.nextInt(words.size)), secret) } + row(secret, secret)
                val left = (0..6).map { left(words, rows.take(it)) }
                assertEquals(95, left[0])
                assertEquals(0, left[6])
                assertTrue("$rows", left[5] >= 20 && left.zipWithNext().all { (a, b) -> a >= b })
            }
        }
    }

    @Test
    fun playsWhatIsAllowed() {
        val solver = SpellSolver.of(SpellLanguage.FRENCH)
        val grids = listOf(
            listOf(row("LOGER", "LOGER")), listOf("AVOIR", "MAGOT", "POULE", "JOKER", "BANDE", "LIVRE").map { row(it, "TITRE") },
            listOf(row("POULE", "LOGER"), row("LONGE", "LOGER")), listOf(row("AVOIR", "MAGOT"))
        )
        val first = solver.advise(grids, 10, emptySet())
        assertTrue(first.isNotEmpty() && first.all { it.grid >= 2 })
        assertFalse(first.any { a -> grids[a.grid].any { it.word == a.word } })
        val refused = first.take(3).map { it.word }.toSet()
        assertFalse(solver.advise(grids, 10, refused).any { it.word in refused })
        assertTrue(solver.advise(grids.map { listOf(row("LOGER", "LOGER")) }, 10, emptySet()).isEmpty())
        // Colors that no word explains, because ours are not all those of the game.
        val strange = listOf(SpellRow("ZZXQX", 31 xor 1), SpellRow("AVOIR", 0))
        assertTrue(solver.advise(listOf(strange, strange, strange, strange), 0, emptySet()).isNotEmpty())
    }

    @Test
    fun takesAWordThatIsKnown() {
        val solver = SpellSolver.of(SpellLanguage.FRENCH)
        val known = listOf(row("POULE", "LOGER"), row("LOUER", "LOGER"), row("LEGER", "LOGER"))
        val best = solver.advise(listOf(listOf(row("AVOIR", "MAGOT")), known, emptyList(), emptyList()), -20, emptySet())[0]
        assertEquals("LOGER" to 1, best.word to best.grid)
        assertEquals(1f, best.chance, 0.01f)
    }

    @Test
    fun tellsTheLanguage() {
        val none = List(4) { emptyList<SpellRow>() }
        fun keyboard(vararg rows: String) = SpellKeyboard(rows.withIndex().flatMap { (i, row) -> row.map { it to Area(0, i, 1, i + 1) } }.toMap(), null)
        val azerty = keyboard("AZERTYUIOP", "QSDFGHJKLM", "WXCVBN")
        val qwerty = keyboard("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
        for (usual in SpellLanguage.entries) {
            assertEquals(usual, SpellSolver.language(none, null, usual))
            assertEquals(SpellLanguage.FRENCH, SpellSolver.language(none, azerty, usual))
            assertEquals(SpellLanguage.SPANISH, SpellSolver.language(none, keyboard("QWERTYUIOP", "ASDFGHJKLÑ", "ZXCVBNM"), usual))
            assertEquals(SpellLanguage.FRENCH, SpellSolver.language(listOf(listOf(row("AVOIR", "MAGOT")), listOf(row("POULE", "LOGER"))), null, usual))
            assertEquals(SpellLanguage.ENGLISH, SpellSolver.language(listOf(listOf(row("WHICH", "THEIR")), listOf(row("STORY", "WORLD"))), qwerty, usual))
            assertEquals(SpellLanguage.SPANISH, SpellSolver.language(listOf(listOf(row("MUJER", "LUGAR")), listOf(row("TIENE", "HACER"))), qwerty, usual))
        }
        assertEquals(SpellLanguage.ENGLISH, SpellSolver.language(none, qwerty, SpellLanguage.ENGLISH))
    }

    /** Against somebody who always writes the most likely word, where it brings the most points. */
    @Test
    fun winsMostGames() {
        var total = 0f
        for (language in SpellLanguage.entries) {
            val words = SpellWords.of(language)
            val solver = SpellSolver.of(language)
            solver.warmUp()
            val random = Random(5)
            val likely = Riddle.of(words, emptyList()).candidates.take(2000)
            var won = 0f
            var longest = 0L
            for (game in 0 until GAMES) {
                val secrets = if (game % 2 == 0) List(4) { likely.random(random) } else last
                last = secrets
                val rows = List(4) { ArrayList<SpellRow>() }
                val scores = IntArray(2)
                var player = game % 2
                while (true) {
                    val open = (0 until 4).filter { i -> rows[i].size < 6 && rows[i].lastOrNull()?.colors != SpellRules.FOUND }
                    if (open.isEmpty()) break
                    val before = open.associateWith { Riddle.of(words, rows[it]) }
                    val (grid, word) = if (player == 0) {
                        val start = System.nanoTime()
                        val best = solver.advise(rows, scores[0] - scores[1], emptySet())[0]
                        longest = maxOf(longest, System.nanoTime() - start)
                        best.grid to words.find(best.word)
                    } else open.maxByOrNull { before[it]!!.chances[0] * before[it]!!.left }!!.let { it to before[it]!!.candidates[0] }
                    rows[grid].add(SpellRow(words.text(word), words.colors(word, secrets[grid])))
                    scores[player] += before[grid]!!.left - left(words, rows[grid])
                    player = 1 - player
                }
                won += if (scores[0] > scores[1]) 1f else if (scores[0] == scores[1]) 0.5f else 0f
            }
            println("$language: $won of $GAMES games won, at most ${longest / 1_000_000} ms")
            assertTrue("$language took $longest", longest < 3_000_000_000)
            total += won
        }
        // 72 in 100 over thousands of games.
        assertTrue("$total", total > 3 * GAMES * 0.6f)
    }

    private var last: List<Int> = emptyList()

    private companion object {
        const val GAMES = 16
    }
}
