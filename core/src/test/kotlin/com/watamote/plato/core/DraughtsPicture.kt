package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.Random

/** Draws a game of draughts as it shows on a phone. Coordinates are those of a screen of 720 x 1640 pixels. */
internal class DraughtsPicture(
    private val board: DraughtsBoard,
    /** My color: 1 for the light one. */
    private val me: Int,
    private val width: Int = 720, height: Int = 1640,
    private val marks: List<Int> = emptyList(),
    /** The piece that I touched, and where it can go. */
    private val chosen: Int = -1, private val dots: List<Int> = emptyList(),
    /** What is written below the board. */
    private val isMyTurn: Boolean = true,
    private val hasHeader: Boolean = true,
    /** On a red king. */
    private val crown: Int = 0xecc8a8
) {
    private val size = board.rules.size
    val grid = ChessGrid(20.5f, 471.5f, 678.8f / size, size)
    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        val p = grid.pitch
        fill(Rectangle2D.Float(0f, 0f, 720f, image.height / unit), 0x1f1a17)
        fill(Rectangle2D.Float(0f, grid.top - 21, 720f, size * p + 42), 0xc79a58)
        val random = Random(3)
        for (row in 0 until size) for (column in 0 until size) {
            val x = grid.left + column * p
            val y = grid.top + row * p
            fill(Rectangle2D.Float(x, y, p, p), if (board.rules.square(row, column) < 0) 0xf6cf93 else 0x8a4d2b)
            for (i in 0 until 9) fill(Rectangle2D.Float(x + i * p / 9, y, p / 9, p), if (random.nextBoolean()) 0xffffff else 0, random.nextInt(14))
        }
        for (i in 0 until 3) {
            fill(Rectangle2D.Float(grid.left, grid.top, size * p, 1.5f * i + 1), 0, 40)
            fill(Rectangle2D.Float(grid.left, grid.top, 1.5f * i + 1, size * p), 0, 40)
        }
        for (s in marks) edge(s, 0xffd028)
        if (chosen >= 0) edge(chosen, 0x48a7fc)
        for (s in 0 until board.rules.squares) piece(s, board[s] * me)
        for (s in dots) {
            val x = grid.left + (board.rules.column(s) + 0.5f) * p
            val y = grid.top + (board.rules.row(s) + 0.5f) * p
            fill(Ellipse2D.Float(x - 0.2f * p, y - 0.2f * p, 0.4f * p, 0.4f * p), 0xc0a890)
            fill(Ellipse2D.Float(x - 0.15f * p, y - 0.15f * p, 0.3f * p, 0.3f * p), 0x3c2115)
        }
        if (isMyTurn && hasHeader) fill(RoundRectangle2D.Float(388f, 178f, 166f, 58f, 58f, 58f), 0x1686ef)
        fill(RoundRectangle2D.Float(87f, 1387f, 544f, 112f, 40f, 40f), 0x0b0908)
        g.color = Color(if (isMyTurn) 0x3aa5ea else 0xffffff)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 40)
        g.drawString(if (isMyTurn) "Votre tour" else "Tour des blancs", 265f, 1456f)
        return Frame(width, image.height, image.getRGB(0, 0, width, image.height, null, 0, width))
    }

    private fun edge(square: Int, color: Int) {
        val p = grid.pitch
        g.color = Color(color)
        g.stroke = BasicStroke(4.5f)
        g.draw(Rectangle2D.Float(grid.left + board.rules.column(square) * p + 2, grid.top + board.rules.row(square) * p + 2, p - 4, p - 4))
    }

    /** @param kind 1 and 2 for a light man and king, negative ones are red */
    private fun piece(square: Int, kind: Int) {
        if (kind == 0) return
        val p = grid.pitch
        val x = grid.left + (board.rules.column(square) + 0.5f) * p
        val y = grid.top + (board.rules.row(square) + 0.5f) * p
        fun disk(r: Float, dy: Float = 0f) = Ellipse2D.Float(x - r * p, y - r * p + dy * p, 2 * r * p, 2 * r * p)
        fill(disk(0.45f, 0.03f), 0x150904, 150)
        val (light, dark) = if (kind > 0) Color(0xf0e4cb) to Color(0xa89a80) else Color(0xc92626) to Color(0x5a0c0c)
        g.paint = GradientPaint(x, y - 0.43f * p, light, x, y + 0.43f * p, dark)
        g.fill(disk(0.435f))
        // The middle is hollow: the light comes from the other side.
        g.paint = GradientPaint(x, y - 0.35f * p, dark, x, y + 0.25f * p, light)
        g.fill(disk(0.345f))
        g.color = dark
        g.stroke = BasicStroke(0.02f * p)
        g.draw(disk(0.345f))
        if (kind in -1..1) return g.draw(disk(0.15f))
        val color = if (kind > 0) 0x6b4226 else crown
        fun dot(px: Float, py: Float, r: Float) = fill(Ellipse2D.Float(x + (px - r) * p, y + (py - r) * p, 2 * r * p, 2 * r * p), color)
        dot(0f, -0.196f, 0.046f)
        dot(-0.232f, -0.106f, 0.03f)
        dot(0.235f, -0.106f, 0.03f)
        fill(Path2D.Float().apply {
            moveTo(x - 0.169f * p, y + 0.123f * p)
            for ((dx, dy) in listOf(-0.232f to -0.09f, -0.1f to 0f, -0.06f to -0.1f, 0f to -0.16f, 0.06f to -0.1f, 0.1f to 0f, 0.235f to -0.09f, 0.169f to 0.123f)) {
                lineTo(x + dx * p, y + dy * p)
            }
            closePath()
        }, color)
        fill(Rectangle2D.Float(x - 0.169f * p, y + 0.149f * p, 0.338f * p, 0.053f * p), color)
    }

    private fun fill(shape: Shape, color: Int, alpha: Int = 255) {
        g.color = Color(color shr 16 and 255, color shr 8 and 255, color and 255, alpha)
        g.fill(shape)
    }
}
