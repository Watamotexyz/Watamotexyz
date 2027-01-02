package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Reads real screenshots: -Pplato.chess=a.png,b.png */
class ChessReplayTest {
    @Test
    fun replay() {
        val files = System.getProperty("plato.chess").orEmpty().split(',').filter { it.isNotEmpty() }
        assumeTrue(files.isNotEmpty())
        for (file in files) {
            val image = ImageIO.read(File(file))
            val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val frame = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
            val start = System.nanoTime()
            val found = ChessDetector.find(frame)
            println("== ${File(file).name}: ${found?.run { "board at $left,$top, squares of $pitch" }} in ${(System.nanoTime() - start) / 1000} us")
            if (found == null) continue
            println("  taken for: " + listOfNotNull(
                FourDetector.findGrid(frame)?.let { "four" }, BoxDetector.findGrid(frame)?.let { "boxes" }, SceneDetector.findArena(frame)?.let { "golf" },
                WordDetector.find(frame)?.let { "words" }, BankrollDetector.findGrid(frame)?.let { "bankroll" }
            ))
            val turn = SceneDetector.detectTurn(frame)
            val isRight = turn == null || turn.x > frame.width / 2
            val side = ChessDetector.mySide(sharp, sharp.width, isRight)
            println("  my turn ${turn != null}, live ${ChessDetector.isLive(frame, found)}, clock ${ChessDetector.clock(sharp, sharp.width, isRight)}")
            val grid = ChessDetector.adjust(sharp, found.scaled(sharp.width / frame.width.toFloat()))
            val before = System.nanoTime()
            val sight = ChessDetector.read(sharp, grid, side) ?: continue
            println("  read in ${(System.nanoTime() - before) / 1000} us, unclear ${sight.unclear.map { Chess.name(it) }}, side ${sight.mySide}, last move ${sight.lastMove?.let { (a, b) -> Chess.name(a) + Chess.name(b) }}")
            println("  ${ChessBoard.of(sight.squares, Chess.WHITE) ?: ChessBoard.of(sight.squares, Chess.BLACK)}")
            println("  learned: ${ChessDetector.learn(sharp, grid, side) != null}, side guessed ${ChessDetector.read(sharp, grid, 0)?.mySide}")
        }
    }
}
