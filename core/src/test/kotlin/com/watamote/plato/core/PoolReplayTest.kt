package com.watamote.plato.core

import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Real screenshots, given with -Pplato.pool=shot.png,... */
class PoolReplayTest {
    private val files = System.getProperty("plato.pool").orEmpty().split(",").filter { it.isNotBlank() }.map { File(it.trim()) }

    @Test
    fun readsRealTables() {
        assumeTrue(files.isNotEmpty())
        for (file in files) {
            val image = ImageIO.read(file)
            val pixels = IntArray(image.width * image.height).also { image.getRGB(0, 0, image.width, image.height, it, 0, image.width) }
            val scale = image.width.toFloat() / Frame.WORK_WIDTH
            val frame = Frame.downscale(pixels, image.width, image.height)
            repeat(20) { PoolDetector.find(frame) }
            val start = System.nanoTime()
            val found = PoolDetector.find(frame)
            println("found in ${(System.nanoTime() - start) / 1e6} ms, other game: ${otherGame(frame)}")
            println("${file.name}: " + if (found == null) "no table" else "table at ${found.left} ${found.top}, unit ${found.unit}")
            if (found == null) continue
            val area = found.area(frame.width, frame.height)
            val sharp = crop(pixels, image.width, area, scale)
            var scene: PoolScene? = null
            repeat(8) {
                val start = System.nanoTime()
                scene = PoolDetector.read(sharp, found.inside(area, scale))
                if (it == 7) println("read in ${(System.nanoTime() - start) / 1e6} ms")
            }
            scene?.let { s ->
                if (0 in s.balls) repeat(30) {
                    val start = System.nanoTime()
                    val (aim, power) = PoolDetector.watch(sharp, s.place, s.balls.x[0], s.balls.y[0])
                    if (it == 29) println("watched in ${(System.nanoTime() - start) / 1e6} ms: ${aim?.angle} $power, in hand ${s.inHand}")
                }
            }
            assertNotNull(file.name, scene)
            val s = scene!!
            val place = s.place.outside(area, scale)
            println("place ${place.left * scale} ${place.top * scale} unit ${place.unit * scale}, power ${s.power}")
            println("aim ${s.aim?.let { "${Math.toDegrees(it.angle.toDouble())} ghost ${place.toImage(it.ghost.x, it.ghost.y).let { p -> "${p.x * scale} ${p.y * scale}" }}" }}")
            for (b in 0..15) if (b in s.balls) println("  $b: " + place.toImage(s.balls.x[b], s.balls.y[b]).let { "%.1f %.1f".format(it.x * scale, it.y * scale) })
        }
    }

    private fun crop(pixels: IntArray, width: Int, area: Area, scale: Float): Frame {
        val left = (area.left * scale).toInt()
        val top = (area.top * scale).toInt()
        val w = (area.right * scale).toInt() - left
        val h = (area.bottom * scale).toInt() - top
        return Frame(w, h, IntArray(w * h) { pixels[(top + it / w) * width + left + it % w] })
    }
}
