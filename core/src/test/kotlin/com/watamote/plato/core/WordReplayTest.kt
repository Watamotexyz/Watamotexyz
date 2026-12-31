package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Reads real screenshots: -Pplato.words=a.png,b.png */
class WordReplayTest {
    @Test
    fun replay() {
        val files = System.getProperty("plato.words").orEmpty().split(',').filter { it.isNotEmpty() }
        assumeTrue(files.isNotEmpty())
        for (file in files) {
            val image = ImageIO.read(File(file))
            val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val frame = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
            val turn = SceneDetector.detectTurn(frame, SceneDetector.header(frame.width, frame.height).bottom)
            val grid = WordDetector.find(frame)
            println("== ${File(file).name}: grid ${grid?.columns} at ${grid?.left},${grid?.top}, turn ${turn != null}")
            if (grid == null) continue
            val start = System.nanoTime()
            val board = WordDetector.read(sharp, grid.scaled(sharp.width / frame.width.toFloat()))
            println("  read in ${(System.nanoTime() - start) / 1000} us: $board")
            if (board == null) continue
            val solver = WordSolver(board, WordDictionary.of(board.language ?: WordLanguage.ENGLISH))
            println("  ${solver.words.size} words in ${(System.nanoTime() - start) / 1000} us")
            var last: FoundWord? = null
            repeat(14) {
                val word = solver.next(last) ?: return@repeat
                print("  $word ${word.points}${if (word.isSure) "" else "?"} ${word.path}")
                solver.remove(word)
                last = word
            }
            println()
        }
    }
}
