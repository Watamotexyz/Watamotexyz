package com.watamote.plato.core

import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
import java.awt.geom.Area as Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws a game of Ocho as it shows on a phone. Coordinates are those of a screen of 720 pixels.
 * @param lit my cards that are not dark, by their place in [hand]
 * @param others how many cards the other players have, in the order of the clock
 */
internal class OchoPicture(
    val top: Int, val hand: List<Int>, val lit: Set<Int>, val others: List<Int>,
    val isClockwise: Boolean = true, val isMyTurn: Boolean = true,
    val width: Int = 720, val height: Int = 1640, val shift: Float = 0f
) {
    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        fill(Rectangle2D.Float(0f, 0f, 720f, height / unit), 0x1d2c31)
        // The cards to draw, and the arrows.
        fill(RoundRectangle2D.Float(112f, 430f + shift, 136f, 183f, 20f, 20f), 0x66ccff)
        fill(RoundRectangle2D.Float(116f, 434f + shift, 110f, 148f, 20f, 20f), 0xffffff)
        fill(Rectangle2D.Float(124f, 444f + shift, 92f, 129f), 0x45324a)
        arrow(235f, 375f + shift, 0.0)
        arrow(485f, 667f + shift, Math.PI)
        for ((i, cards) in others.withIndex()) {
            val x = if (others.size == 1) 445f else 115f + 490f * i / (others.size - 1)
            val y = if (others.size > 1 && i in 1 until others.size - 1 || others.size == 1) 227f else 323f
            val digits = "$cards"
            for ((k, c) in digits.withIndex()) g.glyph(OpenSans.BOLD[c - '0'], x + (k - (digits.length - 1) / 2f) * 23f, y + shift - 14f, 28f, 0xfaeebe)
        }
        card(top, 270f, 398f + shift, true)
        val first = hand.take(7)
        val rest = hand.drop(7)
        val low = 1054f + shift
        for ((i, card) in first.withIndex()) card(card, 360f - (180f + 73f * (first.size - 1)) / 2 + 73f * i, low, i in lit)
        for ((i, card) in rest.withIndex()) card(card, 360f - (180f + 73f * (rest.size - 1)) / 2 + 73f * i, low + 77f, 7 + i in lit)
        fill(Ellipse2D.Float(313f, low + 312f, 94f, 94f), if (isMyTurn) 0x1787ef else 0x787878)
        if (isMyTurn) fill(RoundRectangle2D.Float(276f, low + 403f, 168f, 60f, 60f, 60f), 0x1687ef)
        return Frame(width, height, image.getRGB(0, 0, width, height, null, 0, width))
    }

    private fun card(card: Int, x: Float, y: Float, isLit: Boolean) {
        fill(RoundRectangle2D.Float(x - 2, y - 1, 184f, 250f, 28f, 28f), 0x111c20)
        fill(RoundRectangle2D.Float(x, y, 180f, 245f, 26f, 26f), 0xffffff)
        val inside = RoundRectangle2D.Float(x + 13.5f, y + 15.5f, 153f, 214f, 12f, 12f)
        val color = when (Ocho.colorOf(card)) { 0 -> 0xf5403c; 1 -> 0xfbc628; 2 -> 0x7bc62f; 3 -> 0x1a98ed; else -> 0x45324a }
        fill(inside, color)
        fill(RoundRectangle2D.Float(x + 35f, y + 56f, 110f, 134f, 90f, 90f), 0xffffff)
        OchoSymbols.ALL.firstOrNull { it.first == Ocho.kindOf(card) }?.let { symbol(it.second, x + 14f, y + 15.5f) }
        if (!isLit) {
            g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.467f)
            fill(RoundRectangle2D.Float(x, y, 180f, 245f, 26f, 26f), 0)
            g.composite = AlphaComposite.SrcOver
        }
    }

    /** From what the detector knows: 20 columns and 18 rows of 2.5 pixels, next to the corner. */
    private fun symbol(cells: FloatArray, x: Float, y: Float) {
        val low = cells.min()
        val high = cells.max()
        val picture = BufferedImage(20, 18, BufferedImage.TYPE_INT_ARGB)
        for (i in cells.indices) picture.setRGB(i % 20, i / 20, ((255 * (cells[i] - low) / (high - low)).toInt() shl 24) or 0xffffff)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(picture, AffineTransform(2.5, 0.0, 0.0, 2.5, x + 4.0, y + 2.5), null)
    }

    /** A quarter of a circle with its head at the end, turned by [turn] around [x], [y]. */
    private fun arrow(x: Float, y: Float, turn: Double) {
        val before = g.transform
        g.translate(x.toDouble(), y.toDouble())
        g.rotate(turn)
        // The other way, the head is at the other end.
        if (!isClockwise) g.transform(AffineTransform(0.0, -1.0, -1.0, 0.0, -15.0, -5.0))
        val ring = Shape(Ellipse2D.Float(-60f, -53f, 102f, 106f)).apply {
            subtract(Shape(Ellipse2D.Float(-34f, -27f, 54f, 54f)))
            intersect(Shape(Arc2D.Float(-157f, -148f, 296f, 296f, 80f, 145f, Arc2D.PIE)))
        }
        fill(ring, 0x5f6c72)
        fill(Path2D.Float().apply {
            moveTo(-16f, -64f)
            lineTo(19f, -43f)
            lineTo(-8f, -13f)
            closePath()
        }, 0x5f6c72)
        g.transform = before
    }

    private fun fill(shape: java.awt.Shape, color: Int) {
        g.color = Color(color)
        g.fill(shape)
    }
}
