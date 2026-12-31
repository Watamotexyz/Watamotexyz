package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import kotlin.system.measureTimeMillis

class BrainsTest {
    private val thread = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }
    private fun start(task: () -> Unit) {
        thread.execute(task)
    }

    private fun waitFor(what: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!what()) {
            assertTrue("too long", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun answersAreReadyBeforeTheyAreAsked() {
        val ahead = Ahead<Int, String>(::start)
        ahead.expect({ listOf(1, 2) }, { board, _ -> "quick $board" }, { board, _ -> if (board == 1) "deep 1" else null })
        waitFor { ahead[1] == "deep 1" }
        assertEquals("quick 2", ahead[2])
        assertNull(ahead[3])
        // Something else is expected: the first ones are of no use any more.
        ahead.expect({ listOf(3) }, { board, _ -> "quick $board" })
        waitFor { ahead[3] != null }
        assertNull(ahead[1])
    }

    @Test
    fun thinkingAheadStopsAtOnce() {
        val ahead = Ahead<Int, String>(::start)
        var isRunning = false
        var isStopped = false
        ahead.expect({ listOf(1) }, { _, budget ->
            isRunning = true
            try {
                while (true) budget.check()
            } catch (e: OutOfTime) {
                isStopped = true
                throw e
            }
            @Suppress("UNREACHABLE_CODE") "never"
        })
        waitFor { isRunning }
        ahead.stop()
        waitFor { isStopped }
        assertNull(ahead[1])
        // The thread is free for the next one.
        ahead.expect({ listOf(2) }, { _, _ -> "done" })
        waitFor { ahead[2] != null }
    }

    @Test
    fun fourInARowOpensLikeTheSolver() {
        val brain = FourBrain(::start)
        val solver = FourSolver(choiceMs = 20)
        val boards = listOf(FourBoard(0, 0)) + (0 until FourSolver.COLUMNS).map { FourBoard(0, FourSolver.bit(it, 0)) }
        for (board in boards) {
            val quick = brain.advise(board, 0)!!
            val sure = solver.advise(board.mine, board.theirs, Budget.ofMillis(20_000))!!
            assertEquals(sure.outlook, quick.outlook)
            val cell = FourSolver.bit(quick.column, quick.row)
            assertTrue(FourSolver.possible(board.theirs) and cell != 0L)
            // Does this one really lead there?
            val answer = solver.advise(board.theirs, board.mine or cell, Budget.ofMillis(20_000))!!
            assertEquals(mapOf(Outlook.WIN to Outlook.LOSS, Outlook.DRAW to Outlook.DRAW, Outlook.LOSS to Outlook.WIN)[quick.outlook], answer.outlook)
        }
    }

    @Test
    fun fourInARowPreparesEveryAnswer() {
        val brain = FourBrain(::start)
        val board = FourBoard(FourSolver.bit(3, 0) or FourSolver.bit(3, 2), FourSolver.bit(3, 1) or FourSolver.bit(3, 3))
        brain.expect(board, brain.advise(board, 5000)!!.also { assertEquals(3, it.column) })
        Thread.sleep(1500)
        val mine = board.mine or FourSolver.bit(3, 4)
        for (column in listOf(0, 1, 2, 4, 5, 6, 3)) {
            val next = FourBoard(mine, board.theirs or if (column == 3) FourSolver.bit(3, 5) else FourSolver.bit(column, 0))
            val took = measureTimeMillis { assertNotNull(brain.advise(next, 5000)) }
            assertTrue("column $column took $took ms", took < 40)
        }
    }

    @Test
    fun boxesPrepareTheNextTurn() {
        val layout = BoxLayout(3, 3)
        val brain = BoxBrain(layout, ::start)
        val board = BoxBoard(setOf(layout.horizontal(0, 0), layout.vertical(1, 1)), 0)
        val advice = brain.advise(board, 2000)!!
        brain.expect(board, advice)
        Thread.sleep(1500)
        val after = board.drawn + advice.line
        val reply = (0 until layout.lines).first { line ->
            line !in after && layout.around.none { box -> line in box && box.count { it in after } >= 2 }
        }
        val took = measureTimeMillis { assertNotNull(brain.advise(BoxBoard(after + reply, 0), 2000)) }
        assertTrue("took $took ms", took < 40)
    }

    @Test
    fun closingABoxPreparesTheNextLine() {
        val layout = BoxLayout(3, 3)
        val brain = BoxBrain(layout, ::start)
        val board = BoxBoard(layout.around[4].drop(1).toSet(), 0)
        val advice = brain.advise(board, 2000)!!
        assertEquals(BoxMove.TAKE, advice.move)
        brain.expect(board, advice)
        Thread.sleep(700)
        val took = measureTimeMillis { assertNotNull(brain.advise(BoxBoard(board.drawn + advice.line, 1), 2000)) }
        assertTrue("took $took ms", took < 40)
    }
}
