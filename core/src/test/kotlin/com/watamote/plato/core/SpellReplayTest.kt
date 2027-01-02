package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Reads real screenshots: -Pplato.spell=a.png,b.png */
class SpellReplayTest {
    @Test
    fun replay() {
        val files = System.getProperty("plato.spell").orEmpty().split(',').filter { it.isNotEmpty() }
        assumeTrue(files.isNotEmpty())
        for (file in files) {
            val image = ImageIO.read(File(file))
            val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val frame = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
            val start = System.nanoTime()
            val found = SpellDetector.find(frame)
            val turn = SceneDetector.detectTurn(frame)
            println("== ${File(file).name}: grids at ${found?.top}, turn ${turn != null}, ${(System.nanoTime() - start) / 1000} us")
            if (found == null) continue
            val layout = found.scaled(sharp.width / frame.width.toFloat())
            println("  guesses ${SpellDetector.guesses(frame, found)}, selected ${SpellDetector.selected(frame, found)}, scores ${SpellDetector.scores(sharp, layout)}")
            val grids = SpellDetector.read(sharp, layout)
            for (grid in grids) println("  ${if (grid.isReady) "" else "not ready "}${grid.rows}")
            val top = (layout.bottom + SpellLayout.BELOW_GRIDS * layout.unit).toInt()
            val keyboard = SpellDetector.keyboard(Frame(sharp.width, sharp.height - top, sharp.pixels.copyOfRange(top * sharp.width, sharp.pixels.size)), layout.unit)
            println("  keyboard ${keyboard?.keys?.size} keys ${keyboard?.language}, read in ${(System.nanoTime() - start) / 1000} us")
        }
    }
}
