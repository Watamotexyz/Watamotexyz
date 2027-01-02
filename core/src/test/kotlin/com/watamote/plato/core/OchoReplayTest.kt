package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Reads real screenshots: -Pplato.ocho=a.png,b.png */
class OchoReplayTest {
    @Test
    fun replay() {
        val files = System.getProperty("plato.ocho").orEmpty().split(',').filter { it.isNotEmpty() }
        assumeTrue(files.isNotEmpty())
        for (file in files) {
            val image = ImageIO.read(File(file))
            val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val frame = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
            val start = System.nanoTime()
            val table = OchoDetector.find(frame)
            val found = System.nanoTime()
            println("== ${File(file).name}: ${table?.run { "pile at $left,$top, my turn $isMyTurn" }} in ${(found - start) / 1000} us")
            if (table == null) continue
            val sight = OchoDetector.read(sharp, table.scaled(sharp.width / frame.width.toFloat()))
            println("  read in ${(System.nanoTime() - found) / 1000} us")
            if (sight == null) continue
            println("  top ${sight.top}, hand ${sight.hand}, others ${sight.others.map { "${it.cards} at ${it.at}" }}, clockwise ${sight.isClockwise}")
        }
    }
}
