package com.watamote.plato.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Prints what is read in real screenshots: ./gradlew :core:test --tests '*BankrollReplayTest' -Pplato.grids=a.png,b.png */
class BankrollReplayTest {
    @Test
    fun replay() {
        val files = System.getProperty("plato.grids").orEmpty().split(',').filter { it.isNotBlank() }
        assumeTrue(files.isNotEmpty())
        for (name in files) {
            val image = ImageIO.read(File(name))
            val sharp = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
            val f = Frame.downscale(sharp.pixels, sharp.width, sharp.height)
            println("== ${File(name).name}")
            val small = BankrollDetector.findGrid(f) ?: continue
            val scale = sharp.width / f.width.toFloat()
            repeat(20) { BankrollDetector.read(sharp, small.scaled(scale)) }
            val start = System.nanoTime()
            val grid = BankrollDetector.findGrid(f, small)!!
            val found = System.nanoTime()
            val buttons = BankrollDetector.findButtons(f, grid)
            val pressed = System.nanoTime()
            val s = BankrollDetector.read(sharp, grid.scaled(scale))
            println("board at ${grid.top * scale}, light ${grid.light}, ${(found - start) / 1000} + ${(pressed - found) / 1000} + ${(System.nanoTime() - pressed) / 1000} us")
            println("buttons: buy ${show(buttons.buy)} pass ${show(buttons.pass)} roll ${show(buttons.roll)}, my turn ${buttons.isMyTurn}, header ${SceneDetector.detectTurn(f)}")
            if (s == null) { println("not read"); continue }
            for (p in s.colors.indices) println("player $p ${Integer.toHexString(s.colors[p])} has ${s.cash[p]} (${s.worth[p]}) on ${s.at[p].let { if (it < 0) "?" else Bankroll.squares[it].name }}" +
                " owns ${s.owner.indices.filter { s.owner[it] == p }.joinToString { Bankroll.squares[it].name + " " + s.shown[it] }}")
            println("hidden ${s.owner.indices.filter { s.owner[it] == BankrollSight.HIDDEN }.map { Bankroll.squares[it].name }}, ${s.turnsLeft} turns left, goal ${s.goal}")
            s.offer?.let { o -> println("offer ${Bankroll.squares[o.square].name} ${o.card?.run { "price $price rent $rent building $building extras $extras" }}") }
        }
    }

    private fun show(a: Area?) = a?.run { "$left,$top..$right,$bottom" }
}
