package com.watamote.plato.core

import java.awt.Color
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Draws a game of Bubble Bay as it shows on a phone. Coordinates are those of a screen of 720 x 1640 pixels. */
internal class BayPicture(
    private val shape: BayShape, private val cells: List<Int>,
    private val color: Int, private val next: Int,
    private val width: Int = 720, height: Int = 1640,
    /** The first row, lower than usual. */
    private val down: Float = 0f,
    /** Where I aim, in radians, or null. */
    private val aim: Float? = null,
    /** A bubble in the air, and its color. */
    private val flying: Pair<Pt, Int>? = null,
    private val seed: Int = 1
) {
    private val left = 47f
    private val inner = 626f
    private val top = 359f
    private val pitch = inner / shape.columns
    private val random = Random(seed)
    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        fill(Rectangle2D.Float(0f, 0f, 720f, 1400f), 0x8ecbf8)
        fill(Rectangle2D.Float(0f, 1390f, 720f, 600f), 0xbfd062)
        fill(RoundRectangle2D.Float(266f, 137f, 187f, 155f, 24f, 24f), 0xfffcf0)
        fill(RoundRectangle2D.Float(26f, 338f, 668f, 1058f, 50f, 50f), 0xfdf9ec)
        fill(RoundRectangle2D.Float(left, top, inner, 1016f, 20f, 20f), 0xa4d8fa)
        landscape()
        for (i in 0 until 12) fill(RoundRectangle2D.Float(left + 10 + i * 52.5f, 1137f, 40f, 10f, 8f, 8f), 0xfffcf4)
        val middle = left + inner / 2
        fill(RoundRectangle2D.Float(middle - 45, 1290f, 90f, 80f, 40f, 40f), 0xd69a54)
        aim?.let(::dots)
        ball(middle, top + 1.404f * inner, 33f, color)
        if (next != Bay.NONE) ball(middle, top + 1.54f * inner, 23f, next)
        for (i in cells.indices) if (cells[i] != Bay.NONE) {
            ball(left + shape.x(i) * pitch + random.nextInt(-2, 3), top + down + pitch / 2 - 2 + shape.y(i) * pitch + random.nextInt(-2, 3), pitch * 0.47f, cells[i])
        }
        flying?.let { (p, kind) -> ball(left + p.x * pitch, top + down + pitch / 2 + p.y * pitch, pitch * 0.47f, kind) }
        return Frame(width, image.height, image.getRGB(0, 0, width, image.height, null, 0, width))
    }

    private fun landscape() {
        fill(Ellipse2D.Float(left - 40, 600f, 170f, 110f), 0xffffff, 170)
        fill(Rectangle2D.Float(left, 960f, inner, 130f), 0x32a6dc)
        fill(Ellipse2D.Float(left, 900f, 150f, 110f), 0xc3ab96)
        fill(Ellipse2D.Float(420f, 850f, 253f, 110f), 0x8cb34c)
        fill(Rectangle2D.Float(572f, 840f, 101f, 80f), 0xf0dcc0)
        fill(Path2D.Float().apply { moveTo(560f, 850f); lineTo(620f, 800f); lineTo(673f, 850f); closePath() }, 0xe07c54)
        fill(Rectangle2D.Float(left, 1080f, inner, 90f), 0xf3d9ad)
        fill(Rectangle2D.Float(left, 1170f, inner, 205f), 0xb6cb5a)
    }

    private fun dots(angle: Float) {
        var x = left + inner / 2
        var y = top + 1.404f * inner
        var dx = 40 * cos(angle)
        while (y > top + down + pitch * (shape.rows - 1).coerceAtMost(4)) {
            x += dx
            y -= 40 * sin(angle)
            if (x < left + pitch / 2 || x > left + inner - pitch / 2) {
                dx = -dx
                x += 2 * dx
            }
            fill(Ellipse2D.Float(x - 9, y - 9, 18f, 18f), 0xfffaeb)
            fill(Ellipse2D.Float(x - 7, y - 7, 14f, 14f), 0xffb90a)
        }
    }

    private fun ball(x: Float, y: Float, r: Float, kind: Int) {
        val (light, dark) = COLORS[kind]
        g.paint = RadialGradientPaint(x - 0.3f * r, y - 0.35f * r, 1.5f * r, floatArrayOf(0f, 0.25f, 1f), arrayOf(Color(0xffffff), Color(light), Color(dark)))
        g.fill(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r))
    }

    private fun fill(shape: Shape, color: Int, alpha: Int = 255) {
        g.color = Color(color shr 16 and 255, color shr 8 and 255, color and 255, alpha)
        g.fill(shape)
    }

    private companion object {
        val COLORS = listOf(
            0 to 0, 0xf82338 to 0xb4000c, 0xff8c1e to 0xd05a00, 0xffc814 to 0xe09a00, 0x32b428 to 0x0c9614,
            0x1ed2d7 to 0x0a9aa0, 0x0a5af5 to 0x0032b4, 0x9614f5 to 0x5a00a8, 0xff3cc8 to 0xc00a8c
        )
    }
}
