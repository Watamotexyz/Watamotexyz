package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.abs

/** Draws a character of [OpenSans], centered on [middle]. */
internal fun Graphics2D.glyph(cells: FloatArray, middle: Float, y: Float, size: Float, color: Int) {
    val low = cells.min()
    val high = cells.max()
    val rows = Ink.ROWS
    val columns = cells.size / rows
    val picture = BufferedImage(columns + 2, rows + 2, BufferedImage.TYPE_INT_ARGB)
    for (r in 0 until rows + 2) for (c in 0 until columns + 2) {
        val ink = if (r in 1..rows && c in 1..columns) (cells[(r - 1) * columns + c - 1] - low) / (high - low) else 0f
        picture.setRGB(c, r, ((255 * ink).toInt() shl 24) or color)
    }
    val k = (size / rows).toDouble()
    setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    drawImage(picture, AffineTransform(k, 0.0, 0.0, k, middle - (columns / 2.0 + 1) * k, y - k), null)
}

/** Draws a game of Bankroll as it shows on a phone. Coordinates are those of a screen of 720 x 1640 pixels. */
internal class BankrollPicture(
    val cash: IntArray, val worth: IntArray, val at: IntArray, val owner: IntArray, val rents: IntArray, val turns: Int,
    val goal: Int = 3000, val canRoll: Boolean = true, val myTurn: Boolean = true,
    /** The card of a city: its square and what it says. */
    val card: Pair<Int, BankrollFacts.Card>? = null,
    val width: Int = 720, val height: Int = 1640, val top: Float = 426f
) {
    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        fill(Rectangle2D.Float(0f, 0f, 720f, height / unit), 0x4f4a50)
        write("$" + commas(goal), 141f, 117f, 21f, 0x78d228, OpenSans.BOLD)
        write("$turns", 454f, 158f, 21f, 0xffffff, OpenSans.REGULAR)
        fill(RoundRectangle2D.Float(0f, top + 14, 720f, 723f, 32f, 32f), 0x94a7ae)
        fill(RoundRectangle2D.Float(0f, top, 720f, 719f, 32f, 32f), 0xffffff)
        fill(RoundRectangle2D.Float(107f, top + 108, 506f, 504f, 20f, 20f), 0xc1d4db)
        for (i in 0 until Bankroll.count) square(i)
        val shares = at[0] == at[1]
        for (p in 1 downTo 0) {
            val c = corner(at[p])
            if (shares) pawn(c.x + if (p == 0) 24f else 64f, c.y + 26f, 0.57f, p, p == 0) else pawn(c.x + 43.5f, c.y + 36.5f, 1f, p, p == 0)
        }
        pawn(58f, top + 814, 1f, 1, false)
        pawn(658f, top + 814, 1f, 0, false)
        fill(circle(147f, top + 821, 42f), 0xf05a8c)
        fill(circle(573f, top + 821, 48f), if (myTurn) BLUE else 0x787878)
        fill(circle(573f, top + 821, 40f), 0x14141e)
        if (myTurn) fill(RoundRectangle2D.Float(489f, top + 867, 167f, 60f, 60f, 60f), BLUE)
        amounts(1, 60f, top + 904)
        amounts(0, 486f, top + 943)
        if (canRoll) fill(RoundRectangle2D.Float(234f, top + 772, 252f, 100f, 14f, 14f), BLUE)
        card?.let { card(it.first, it.second) }
        return Frame(width, height, image.getRGB(0, 0, width, height, null, 0, width))
    }

    private fun corner(i: Int) = BankrollGrid(top, 1f, 1f).corner(i)
    private fun circle(x: Float, y: Float, r: Float) = Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)
    private fun commas(n: Int) = "%,d".format(java.util.Locale.US, n)

    private fun fill(shape: java.awt.Shape, color: Int, alpha: Int = 255) {
        g.color = Color(color shr 16 and 255, color shr 8 and 255, color and 255, alpha)
        g.fill(shape)
    }

    private fun square(i: Int) {
        val (x, y) = corner(i)
        val s = Bankroll.squares[i]
        if (s.group >= 0) {
            fill(Rectangle2D.Float(x, y, 87f, 29f), LIGHT[s.group])
            fill(Rectangle2D.Float(x, y + 29, 87f, 58f), DARK[s.group])
            if (owner[i] < 0) write("$${s.price}", x + 28, y + 9, 10.5f, 0xffffff, OpenSans.BOLD)
        } else if (s.isForSale) {
            fill(Rectangle2D.Float(x, y, 87f, 87f), 0xf0fafc)
            fill(circle(x + 43, y + 52, 22f), 0xfabe3c)
        } else fill(RoundRectangle2D.Float(x + 7, y + 53, 74f, 26f, 26f, 26f), 0xa0b4be)
        if (owner[i] < 0) return
        fill(Rectangle2D.Float(x + 7, y, 71f, 30f), 0xffffff)
        fill(Rectangle2D.Float(x + 9.5f, y + 2.5f, 66f, 25f), COLORS[owner[i]])
        write("$${rents[i]}", x + 43 - 6f * "$${rents[i]}".length, y + 7.5f, 15f, 0xffffff, OpenSans.BOLD)
    }

    private fun pawn(x: Float, y: Float, k: Float, p: Int, ticked: Boolean) {
        fill(circle(x + 7 * k, y + 24 * k, 26 * k), 0, 60)
        if (ticked) for (down in listOf(0f, 10f)) fill(circle(x, y + down * k, 31 * k), 0x738289)
        fill(circle(x, y + 10 * k, 26 * k), 0xc2d0d7)
        fill(circle(x, y, 26 * k), 0xffffff)
        fill(circle(x, y, 16.5f * k), COLORS[p])
        if (!ticked) return
        g.color = Color.WHITE
        g.stroke = BasicStroke(6 * k)
        g.draw(Path2D.Float().apply { moveTo(x - 9 * k, y); lineTo(x - 2 * k, y + 7 * k); lineTo(x + 11 * k, y - 8 * k) })
    }

    private fun amounts(p: Int, x: Float, y: Float) {
        val end = write((if (cash[p] < 0) "-$" else "$") + commas(abs(cash[p])), x, y, 21f, 0xffffff, OpenSans.BOLD)
        write("($${commas(worth[p])})", end + 9, y, 21f, 0x7ad428, OpenSans.BOLD)
    }

    private fun card(square: Int, c: BankrollFacts.Card) {
        fill(Rectangle2D.Float(0f, 0f, 720f, height / unit), 0, 89)
        fill(RoundRectangle2D.Float(145f, top + 88, 423f, 530f, 24f, 24f), 0xffffff)
        fill(RoundRectangle2D.Float(145f, top + 88, 423f, 70f, 24f, 24f), DARK.getOrElse(Bankroll.squares[square].group) { 0x94a7ae })
        for ((n, value) in listOf(c.price, c.rent, Bankroll.salePrice(c.price)).withIndex()) {
            fun center(text: String, digit: Float) = 216f + 141 * n - 0.4f * digit * text.length
            write("$$value", center("$$value", 25f), top + 224, 25f, 0x2d2d30, OpenSans.BOLD)
            write("+$${c.extras[n]}", center("+$${c.extras[n]}", 18f), top + 279, 18f, 0xaaaaaa, OpenSans.BOLD)
        }
        write("$${c.building}", 486f, top + 473, 25f, 0x2d2d30, OpenSans.BOLD)
        fill(RoundRectangle2D.Float(162f, top + 520, 178f, 70f, 12f, 12f), 0x9fb3bc)
        fill(RoundRectangle2D.Float(374f, top + 520, 177f, 70f, 12f, 12f), BLUE)
    }

    /** @param digit height of a digit
     * @return where the text ends */
    private fun write(text: String, x: Float, y: Float, digit: Float, color: Int, font: List<FloatArray>): Float {
        var at = x
        for (c in text) {
            when (c) {
                ',' -> fill(Rectangle2D.Float(at + 0.08f * digit, y + 0.85f * digit, 0.17f * digit, 0.34f * digit), color)
                '-' -> fill(Rectangle2D.Float(at + 0.05f * digit, y + 0.55f * digit, 0.32f * digit, 0.17f * digit), color)
                '+' -> {
                    fill(Rectangle2D.Float(at + 0.08f * digit, y + 0.45f * digit, 0.6f * digit, 0.15f * digit), color)
                    fill(Rectangle2D.Float(at + 0.3f * digit, y + 0.22f * digit, 0.15f * digit, 0.6f * digit), color)
                }
                '(', ')' -> fill(Rectangle2D.Float(at + 0.12f * digit, y - 0.03f * digit, 0.18f * digit, 1.25f * digit), color)
                '$' -> g.glyph(font[OpenSans.DOLLAR], at + 0.4f * digit, y - 0.07f * digit, 1.17f * digit, color)
                else -> g.glyph(font[c - '0'], at + 0.4f * digit, y, digit, color)
            }
            at += digit * when (c) { ',' -> 0.4f; '(', ')' -> 0.47f; '-' -> 0.45f; else -> 0.8f }
        }
        return at
    }

    companion object {
        const val BLUE = 0x1687ef
        val COLORS = intArrayOf(0xff503c, 0xffdb4e)
        val DARK = intArrayOf(0x8ebb44, 0x58b4f5, 0xae3f6a, 0xf39704, 0x1c906d, 0x905422, 0x6f3ebc, 0xfb532f)
        val LIGHT = intArrayOf(0xa8cb6d, 0x9ed5fc, 0xda4f86, 0xfcbd5c, 0x5ed2ad, 0xde9b67, 0xae7cf5, 0xfb8b75)
    }
}
