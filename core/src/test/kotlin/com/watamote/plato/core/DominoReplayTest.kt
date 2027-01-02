package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Prints what is read in real screenshots: ./gradlew :core:test --tests '*DominoReplayTest' -Pplato.dominoes=a.png,b.png */
class DominoReplayTest {
    @Test
    fun replay() {
        val files = System.getProperty("plato.dominoes").orEmpty().split(',').filter { it.isNotBlank() }
        assumeTrue(files.isNotEmpty())
        for (name in files) {
            val image = ImageIO.read(File(name))
            val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val f = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
            val found = DominoDetector.findBoard(f)
            if (found == null) { println("${File(name).name}: no dominoes"); continue }
            val board = found.scaled(sharp.width / f.width.toFloat())
            println("${File(name).name}: board from ${board.top} to ${board.bottom}, ${if (board.isMyTurn) "my" else "their"} turn")
            repeat(10) { DominoDetector.read(sharp, board) }
            val start = System.nanoTime()
            DominoDetector.findBoard(f)
            val middle = System.nanoTime()
            val s = DominoDetector.read(sharp, board)
            println("  ${(middle - start) / 1000} + ${(System.nanoTime() - middle) / 1000} us")
            if (s == null) { println("  not read: hand ${DominoDetector.readHand(sharp, board)}"); continue }
            println("  hand ${s.hand} of which ${Domino.tiles(s.bright).map(Domino::name)}; line ${s.line.tiles}, ends ${s.line.ends.map { it?.run { "$value${if (isDouble) "d" else ""} at ${at.x},${at.y} to $dx,$dy" } }}")
            println("  they have ${s.theirs}, boneyard ${s.boneyard}, scores ${s.scores}, whole ${s.isWhole}")
        }
    }
}
