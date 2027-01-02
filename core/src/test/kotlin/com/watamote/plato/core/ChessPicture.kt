package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.Random
import kotlin.math.abs

/** Draws a game of chess as it shows on a phone. Coordinates are those of a screen of 720 x 1640 pixels. */
internal class ChessPicture(
    private val board: ChessBoard, private val me: Int, private val skin: Skin,
    private val width: Int = 720, height: Int = 1640,
    private val lastMove: Int = 0,
    private val isMyTurn: Boolean = true,
    /** Squares where the piece that I touched can go. */
    private val dots: List<Int> = emptyList(),
    private val isLive: Boolean = true,
    private val clock: String = "4:56",
    private val grid: ChessGrid = ChessGrid(20.5f, 455f, 84.8f)
) {
    /** @param shapes the outlines of the six kinds in a square of side 1, or null for the usual ones */
    class Skin(
        val light: Int, val dark: Int, val white: Int, val black: Int, val mark: Int = 0xc8ee6e,
        val grain: Int = 14, val frame: Int = 0xb08a50, val shapes: List<Shape>? = null
    )

    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        fill(Rectangle2D.Float(0f, 0f, 720f, image.height / unit), 0x241d1a)
        val size = 8 * grid.pitch
        fill(Rectangle2D.Float(0f, grid.top - 21, 720f, size + 42), skin.frame)
        val random = Random(1)
        for (square in 0 until 64) {
            val c = grid.center(square, me)
            val x = c.x - grid.pitch / 2
            val y = c.y - grid.pitch / 2
            val isMarked = lastMove != 0 && (square == Chess.from(lastMove) || square == Chess.to(lastMove))
            val color = if (isMarked) skin.mark else if (Chess.isLight(square)) skin.light else skin.dark
            fill(Rectangle2D.Float(x, y, grid.pitch, grid.pitch), color)
            // Lines of the wood.
            if (!isMarked && skin.grain > 0) for (i in 0 until 9) {
                fill(Rectangle2D.Float(x + i * grid.pitch / 9, y, grid.pitch / 9, grid.pitch), if (random.nextBoolean()) 0xffffff else 0, random.nextInt(skin.grain))
            }
        }
        // The frame throws a shadow.
        for (i in 0 until 3) {
            fill(Rectangle2D.Float(grid.left, grid.top, size, 1.5f * i + 1), 0, 40)
            fill(Rectangle2D.Float(grid.left, grid.top, 1.5f * i + 1, size), 0, 40)
        }
        for (square in 0 until 64) if (board[square] != 0) grid.center(square, me).let { piece(board[square], it.x, it.y) }
        for (square in dots) grid.center(square, me).let { fill(Ellipse2D.Float(it.x - 13, it.y - 13, 26f, 26f), 0x201008, 160) }
        header()
        fill(RoundRectangle2D.Float(87f, 1423f, 546f, 112f, 40f, 40f), if (isMyTurn) 0x1686ef else 0)
        arrow(148f, -1, 255)
        arrow(572f, 1, if (isLive) 105 else 255)
        return Frame(width, image.height, image.getRGB(0, 0, width, image.height, null, 0, width))
    }

    private fun header() {
        for ((x, side) in listOf(313f to -me, 406f to me)) {
            val knight = Path2D.Float().apply {
                moveTo(x - 19, 156f); lineTo(x + 19, 156f); lineTo(x + 12, 140f); lineTo(x + 16, 112f); lineTo(x, 105f); lineTo(x - 17, 125f); lineTo(x - 3, 130f)
                closePath()
            }
            fill(knight, if (side > 0) 0xd8d4d0 else 0x202020)
            g.stroke = BasicStroke(1.2f)
            g.color = Color.WHITE
            g.draw(knight)
        }
        if (isMyTurn) fill(RoundRectangle2D.Float(393f, 178f, 166f, 58f, 58f, 58f), 0x1686ef)
        write(clock, 552f, if (isMyTurn) 0x1686ef else 0xb0b0b0)
        write("4:12", 92f, if (isMyTurn) 0xb0b0b0 else 0x1686ef)
    }

    private fun arrow(x: Float, side: Int, light: Int) {
        g.color = Color(light, light, light)
        g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(Line2D.Float(x, 1452f, x + 14 * side, 1478f))
        g.draw(Line2D.Float(x + 14 * side, 1478f, x, 1504f))
    }

    private fun piece(piece: Int, x: Float, y: Float) {
        val color = if (piece > 0) skin.white else skin.black
        val p = grid.pitch
        if (skin.shapes != null) {
            val at = java.awt.geom.AffineTransform(p, 0f, 0f, p, x - p / 2, y - p / 2)
            val shape = at.createTransformedShape(skin.shapes[abs(piece) - 1])
            fill(shape, color)
            g.color = if (piece > 0) Color(0x404040) else Color(0x909090)
            g.stroke = BasicStroke(2f)
            g.draw(shape)
            return
        }
        val n = ChessDetector.CELLS
        val outline = ChessPieces.OUTLINES[abs(piece) - 1][0]
        val size = (0.9f * p * unit).toInt()
        val picture = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        for (py in 0 until size) for (px in 0 until size) {
            val cx = (px + 0.5f) / size * n - 0.5f
            val cy = (py + 0.5f) / size * n - 0.5f
            val x0 = kotlin.math.floor(cx).toInt()
            val y0 = kotlin.math.floor(cy).toInt()
            fun at(x: Int, y: Int) = if (x in 0 until n && y in 0 until n) outline[y * n + x] else 0f
            val fx = cx - x0
            val fy = cy - y0
            val v = (at(x0, y0) * (1 - fx) + at(x0 + 1, y0) * fx) * (1 - fy) + (at(x0, y0 + 1) * (1 - fx) + at(x0 + 1, y0 + 1) * fx) * fy
            val alpha = ((v - 0.5f) * 5 + 0.5f).coerceIn(0f, 1f)
            // White ones have a dark edge.
            picture.setRGB(px, py, ((255 * alpha).toInt() shl 24) or if (piece > 0 && v < 0.9f) 0x404040 else color)
        }
        g.drawImage(picture, java.awt.geom.AffineTransform(1 / unit, 0f, 0f, 1 / unit, x - 0.45f * p, y - 0.45f * p), null)
    }

    private fun write(text: String, x: Float, color: Int) {
        var at = x
        for (c in text) {
            if (c == ':') {
                for (y in floatArrayOf(126f, 142f)) fill(Ellipse2D.Float(at + 2, y, 5f, 5f), color)
                at += 9
                continue
            }
            picture(OpenSans.BOLD[c - '0'], 10, Ink.ROWS, at, 120f, 26f * 10 / Ink.ROWS, 26f, color)
            at += 20
        }
    }

    private fun picture(cells: FloatArray, columns: Int, rows: Int, x: Float, y: Float, w: Float, h: Float, color: Int) {
        val low = cells.min()
        val high = cells.max()
        val small = BufferedImage(columns + 2, rows + 2, BufferedImage.TYPE_INT_ARGB)
        for (r in 0 until rows + 2) for (c in 0 until columns + 2) {
            val ink = if (r in 1..rows && c in 1..columns) ((cells[(r - 1) * columns + c - 1] - low) / (high - low) * 2 - 0.5f).coerceIn(0f, 1f) else 0f
            small.setRGB(c, r, ((255 * ink).toInt() shl 24) or color)
        }
        val scale = java.awt.geom.AffineTransform(w / columns, 0f, 0f, h / rows, x - w / columns, y - h / rows)
        g.drawImage(small, scale, null)
    }

    private fun fill(shape: Shape, color: Int, alpha: Int = 255) {
        g.color = Color(color shr 16 and 255, color shr 8 and 255, color and 255, alpha)
        g.fill(shape)
    }

    companion object {
        val WOOD = Skin(0xf5cf92, 0x94552f, 0xb8b2ac, 0x3c3632)

        /** Other outlines than the usual ones, made of a few simple shapes. */
        val OTHER_SHAPES: List<Shape> = run {
            fun part(vararg shapes: Shape): Shape = java.awt.geom.Area().apply { shapes.forEach { add(java.awt.geom.Area(it)) } }
            fun box(x0: Float, y0: Float, x1: Float, y1: Float) = Rectangle2D.Float(x0, y0, x1 - x0, y1 - y0)
            fun disk(x: Float, y: Float, r: Float) = Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)
            fun path(vararg p: Float) = Path2D.Float().apply {
                moveTo(p[0], p[1])
                for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
                closePath()
            }
            val base = box(0.25f, 0.8f, 0.75f, 0.9f)
            listOf(
                part(disk(0.5f, 0.42f, 0.13f), box(0.43f, 0.5f, 0.57f, 0.82f), base),
                part(path(0.35f, 0.82f, 0.45f, 0.5f, 0.2f, 0.52f, 0.25f, 0.35f, 0.5f, 0.15f, 0.75f, 0.35f, 0.7f, 0.82f), base),
                part(path(0.5f, 0.1f, 0.68f, 0.4f, 0.55f, 0.6f, 0.6f, 0.82f, 0.4f, 0.82f, 0.45f, 0.6f, 0.32f, 0.4f), base),
                part(box(0.25f, 0.18f, 0.75f, 0.38f), box(0.35f, 0.3f, 0.65f, 0.82f), base),
                part(path(0.12f, 0.2f, 0.35f, 0.5f, 0.5f, 0.12f, 0.65f, 0.5f, 0.88f, 0.2f, 0.72f, 0.82f, 0.28f, 0.82f), base),
                part(box(0.45f, 0.08f, 0.55f, 0.35f), box(0.35f, 0.15f, 0.65f, 0.24f), disk(0.5f, 0.55f, 0.27f), base)
            )
        }
    }
}
