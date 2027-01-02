package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * Reads "4 in a row" and "dots and boxes" screenshots with the exact code shipped in the app:
 * ./gradlew :core:test -Pplato.grids=/path/a.png,/path/b.png
 */
class FourReplayTest {
    @Test
    fun replay() {
        val inputs = System.getProperty("plato.grids").orEmpty().split(",").filter { it.isNotBlank() }
        assumeTrue("no screenshot given", inputs.isNotEmpty())
        val solver = FourSolver()
        for (path in inputs) {
            val image = ImageIO.read(File(path))
            val full = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
            val frame = Frame.downscale(full, image.width, image.height)
            val turn = SceneDetector.detectTurn(frame)
            val started = System.nanoTime()
            val grid = FourDetector.findGrid(frame)
            println("== ${File(path).name}: turn=$turn golf=${SceneDetector.findArena(frame) != null}")
            println("grid=${grid?.let { "${it.left},${it.top} ${it.width}x${it.height}" }}")
            BoxDetector.findGrid(frame)?.let { showBoxes(frame, it, turn) }
            if (grid == null) continue
            // Off turn there is no pill: look from both sides to check the pieces all the same.
            val views = if (turn != null) listOf(turn) else listOf(Turn(null, 223f, 92.5f), Turn(null, 137f, 92.5f))
            for (view in views) {
                val board = FourDetector.read(frame, grid, view)
                val readMs = (System.nanoTime() - started) / 1_000_000
                println("side=${if (view.x > 180) "right" else "left"} read in $readMs ms: ${if (board == null) "not my move" else ""}")
                if (board == null) continue
                for (r in 5 downTo 0) println((0..6).joinToString(" ") { c ->
                    val bit = FourSolver.bit(c, r)
                    if (board.mine and bit != 0L) "x" else if (board.theirs and bit != 0L) "o" else "."
                })
                val a = solver.advise(board.mine, board.theirs, Budget.ofMillis(2000)) ?: continue
                println("advice: column=${a.column + 1} row=${a.row + 1} ${a.outlook} movesToWin=${a.movesToWin} blocks=${a.blocks} avoid=${a.avoid.map { it + 1 }} nodes=${a.nodes}")
            }
        }
    }

    private fun showBoxes(frame: Frame, grid: BoxGrid, turn: Turn?) {
        println("boxes: ${grid.columns} x ${grid.rows} at ${grid.left},${grid.top} pitch ${grid.pitch}")
        val started = System.nanoTime()
        val reading = BoxDetector.read(frame, grid, turn ?: Turn(null, 251.75f, 133.5f))
        val board = reading.board
        println("read in ${(System.nanoTime() - started) / 1_000_000} ms, sure ${reading.isSure}, lead ${board.lead}")
        val advised = BoxSolver(grid.layout).advise(BooleanArray(grid.layout.lines) { it in board.drawn }, board.lead, Budget.ofMillis(2000))
        fun mark(line: Int, drawn: String) = if (line == advised?.line) "*" else if (line in board.drawn) drawn else " "
        for (r in 0..grid.rows) {
            println((0 until grid.columns).joinToString("o", "o", "o") { mark(grid.layout.horizontal(it, r), "-") })
            if (r < grid.rows) println((0..grid.columns).joinToString(" ") { mark(grid.layout.vertical(it, r), "|") })
        }
        println("advice: ${advised?.move} ${advised?.boxes} ${advised?.outlook}")
    }
}
