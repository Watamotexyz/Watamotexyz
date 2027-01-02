package com.watamote.plato.core

import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.random.Random

/** Where each tile goes on the board, in tiles: 1 is how thick they are. */
internal class DominoLayout(private val random: Random, private val widest: Float = 4.5f) {
    class Placed(val tile: Int, val x: Float, val y: Float, val w: Float, val h: Float, /** The value on the left or at the top. */ val first: Int)

    /** Where a branch goes on. @param side where it can turn: the middle of the last half */
    private class Tip(val x: Float, val y: Float, val dx: Int, val dy: Int, val turn: Pair<Float, Float>?)

    val tiles = ArrayList<Placed>()
    private val tips = arrayOfNulls<Tip>(4)
    private var chain = DominoChain.EMPTY

    fun play(tile: Int, end: Int) {
        val isDouble = Domino.isDouble(tile)
        if (chain.isEmpty) {
            val half = if (isDouble) 0.5f else LENGTH / 2
            tiles.add(Placed(tile, 0f, 0f, 2 * half, if (isDouble) LENGTH else 1f, Domino.low(tile)))
            // End 0 has the lowest value.
            tips[0] = Tip(-half, 0f, -1, 0, null)
            tips[1] = Tip(half, 0f, 1, 0, null)
            if (isDouble) arms(0f, 0f, true)
            chain = chain.play(tile, 0)
            return
        }
        var tip = tips[end]!!
        val value = chain.at(end, true)
        // Too far: it turns where the last tile allows it.
        val far = abs(if (tip.dx != 0) tip.x else tip.y) > (if (tip.dx != 0) widest else widest * 0.6f) || random.nextInt(25) == 0
        if (far && tip.turn != null && !isDouble) {
            val (x, y) = tip.turn!!
            val way = if (tip.dx != 0) (if (tip.dx > 0) -1 else 1) else if (x > 0) -1 else 1
            tip = if (tip.dx != 0) Tip(x, y + way * 0.5f, 0, way, null) else Tip(x + way * 0.5f, y, way, 0, null)
        }
        val depth = if (isDouble) 1f else LENGTH
        val x = tip.x + tip.dx * (GAP + depth / 2)
        val y = tip.y + tip.dy * (GAP + depth / 2)
        val isWide = (tip.dx != 0) != isDouble
        val isForward = tip.dx + tip.dy > 0
        tiles.add(Placed(tile, x, y, if (isWide) LENGTH else 1f, if (isWide) 1f else LENGTH, if (isForward) value else Domino.other(tile, value)))
        val away = GAP + depth
        tips[end] = Tip(tip.x + tip.dx * away, tip.y + tip.dy * away, tip.dx, tip.dy, if (isDouble) null else tip.x + tip.dx * (away - 0.5f) to tip.y + tip.dy * (away - 0.5f))
        if (isDouble && chain.spinner == DominoChain.NONE) arms(x, y, tip.dx != 0)
        chain = chain.play(tile, end)
    }

    private fun arms(x: Float, y: Float, isLineWide: Boolean) {
        tips[2] = if (isLineWide) Tip(x, y - LENGTH / 2, 0, -1, null) else Tip(x - LENGTH / 2, y, -1, 0, null)
        tips[3] = if (isLineWide) Tip(x, y + LENGTH / 2, 0, 1, null) else Tip(x + LENGTH / 2, y, 1, 0, null)
    }

    /** Whether tiles are on each other, or so close that nobody could tell which ones go together. */
    val isMessy get() = tiles.indices.any { i -> (0 until i).count { k -> overlap(tiles[i], tiles[k], 0.3f) } > 1 || (0 until i).any { k -> overlap(tiles[i], tiles[k], -0.02f) } }

    private fun overlap(a: Placed, b: Placed, margin: Float) = abs(a.x - b.x) < (a.w + b.w) / 2 + margin && abs(a.y - b.y) < (a.h + b.h) / 2 + margin

    companion object {
        const val LENGTH = 2.08f
        const val GAP = 0.06f
    }
}

/** Draws a game of dominoes as it shows on a phone. Coordinates are those of a screen that is 720 wide. */
internal class DominoPicture(
    private val hand: List<Int>, private val bright: Int, private val line: List<DominoLayout.Placed>, private val theirs: Int, private val boneyard: Int,
    private val scores: List<Int> = listOf(0, 0, 50), private val isMyTurn: Boolean = true, private val time: Float = 0.8f,
    private val width: Int = 720, private val height: Int = 1640, private val top: Float = 318f, private val skin: Skin = Skin()
) {
    class Skin(val back: Int = 0x2e85d8, val board: Int = 0x2b8bda, val hand: Int = 0x3256b4, val tile: Int = 0xffffff, val pips: Int = 0x000000, val theirs: Int = 0xcde0ef)

    private val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    private val unit = width / 720f
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        scale(unit.toDouble(), unit.toDouble())
    }

    fun draw(): Frame {
        fill(Rectangle2D.Float(0f, 0f, 720f, height / unit), skin.back)
        fill(RoundRectangle2D.Float(52f, top, 616f, 618f, 40f, 40f), skin.board)
        for (y in listOf(top, top + 604)) fill(Rectangle2D.Float(54f, y, 612f, 14f), darker(skin.board))
        fill(Rectangle2D.Float(54f, if (isMyTurn) top + 604 else top, 612f * time, 14f), 0x57fa6d)
        fill(Rectangle2D.Float(0f, top + 772, 720f, 239f), skin.hand)

        val n = theirs
        val pitch = if (n > 9) 560f / (n - 1) else 77.2f
        for (i in 0 until n) back(365 - 31.5f + (i - (n - 1) / 2f) * pitch, -84f, 63f, 132f)
        for (i in 0 until boneyard) back(678f, top + 43.4f * i, 63f, 38f)
        line()
        // As many as needed to fit, which nobody showed us.
        val k = minOf(1f, 9f / hand.size)
        for ((i, tile) in hand.withIndex()) {
            val isBright = bright shr tile and 1 != 0
            tile(365 + (i - (hand.size - 1) / 2f) * 77.2f * k, top + 882 + if (isBright) 0f else 16f, 63f * k, 132f * k, Domino.low(tile), Domino.high(tile), if (isBright) 1f else 0.627f)
        }
        write(": $boneyard", 700f - 18f * "$boneyard".length - 20f, top + 732, 21f)
        for ((value, y) in listOf(scores[1] to top - 207, scores[0] to top + 1065)) write("$value/${scores[2]}", 427f, y, 37f)
        return Frame(width, height, image.getRGB(0, 0, width, height, null, 0, width))
    }

    private fun line() {
        if (line.isEmpty()) return
        val x0 = line.minOf { it.x - it.w / 2 }
        val x1 = line.maxOf { it.x + it.w / 2 }
        val y0 = line.minOf { it.y - it.h / 2 }
        val y1 = line.maxOf { it.y + it.h / 2 }
        val k = minOf(63f, 560f / (x1 - x0), 540f / (y1 - y0))
        for (p in line) tile(360 + (p.x - (x0 + x1) / 2) * k, top + 309 + (p.y - (y0 + y1) / 2) * k, p.w * k, p.h * k, p.first, Domino.other(p.tile, p.first), 1f)
    }

    private fun darker(c: Int, k: Float = 0.85f) = ((c shr 16 and 255) * k).toInt().shl(16) or ((c shr 8 and 255) * k).toInt().shl(8) or ((c and 255) * k).toInt()

    private fun fill(shape: java.awt.Shape, color: Int) {
        g.color = Color(color)
        g.fill(shape)
    }

    private fun back(x: Float, y: Float, w: Float, h: Float) {
        fill(RoundRectangle2D.Float(x, y, w, h, 20f, 20f), 0x000010)
        fill(RoundRectangle2D.Float(x + 2, y + 2, w - 4, h - 4, 16f, 16f), skin.theirs)
    }

    /** Around a point; the pips are where Plato has them. */
    private fun tile(x: Float, y: Float, w: Float, h: Float, first: Int, second: Int, light: Float) {
        val size = minOf(w, h)
        val line = 1.6f * (size / 63).coerceAtLeast(0.7f)
        val round = 0.32f * size
        fill(RoundRectangle2D.Float(x - w / 2, y - h / 2, w, h, round, round), 0)
        fill(RoundRectangle2D.Float(x - w / 2 + line, y - h / 2 + line, w - 2 * line, h - 2 * line, round - line, round - line), darker(skin.tile, light))
        val isWide = w > h
        val blue = darker(0xaacfe8, light)
        if (isWide) fill(Rectangle2D.Float(x - 1, y - 0.42f * h, 2f, 0.84f * h), blue) else fill(Rectangle2D.Float(x - 0.42f * w, y - 1, 0.84f * w, 2f), blue)
        for ((half, value) in listOf(-1 to first, 1 to second)) for ((along, across) in PIPS[value]) {
            val a = 0.524f * size * half + 0.28f * size * along
            val b = 0.28f * size * across
            val r = 0.103f * size
            val (px, py) = if (isWide) x + a to y - b else x + b to y + a
            fill(Ellipse2D.Float(px - r, py - r, 2 * r, 2 * r), skin.pips)
        }
    }

    private fun write(text: String, x: Float, y: Float, digit: Float) {
        var at = x
        for (c in text) {
            when (c) {
                '/' -> {
                    g.color = Color.WHITE
                    val w = 0.2f * digit
                    g.fill(java.awt.geom.Path2D.Float().apply {
                        moveTo(at + 0.3f * digit, y); lineTo(at + 0.3f * digit + w, y); lineTo(at + w, y + digit); lineTo(at, y + digit); closePath()
                    })
                }
                ':' -> for (dy in listOf(0.3f, 0.85f)) fill(Rectangle2D.Float(at, y + dy * digit, 0.17f * digit, 0.15f * digit), 0xffffff)
                ' ' -> Unit
                else -> glyph(OpenSans.BOLD[c - '0'], at + 0.35f * digit, y, digit)
            }
            at += digit * when (c) { '/' -> 0.57f; ':', ' ' -> 0.35f; else -> 0.78f }
        }
    }

    private fun glyph(cells: FloatArray, middle: Float, y: Float, size: Float) {
        val low = cells.min()
        val high = cells.max()
        val rows = Ink.ROWS
        val columns = cells.size / rows
        val picture = BufferedImage(columns + 2, rows + 2, BufferedImage.TYPE_INT_ARGB)
        for (r in 0 until rows + 2) for (c in 0 until columns + 2) {
            val ink = if (r in 1..rows && c in 1..columns) (cells[(r - 1) * columns + c - 1] - low) / (high - low) else 0f
            picture.setRGB(c, r, ((255 * ink).toInt() shl 24) or 0xffffff)
        }
        val k = (size / rows).toDouble()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(picture, AffineTransform(k, 0.0, 0.0, k, middle - (columns / 2.0 + 1) * k, y - k), null)
    }

    private companion object {
        /** Along the tile, then across it. */
        val PIPS = listOf(
            emptyList(), listOf(0 to 0), listOf(-1 to -1, 1 to 1), listOf(-1 to -1, 0 to 0, 1 to 1), listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1),
            listOf(-1 to -1, -1 to 1, 0 to 0, 1 to -1, 1 to 1), listOf(-1 to -1, 0 to -1, 1 to -1, -1 to 1, 0 to 1, 1 to 1)
        )
    }
}
