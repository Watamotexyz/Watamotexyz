package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.hypot

/** Draws on a board what our overlay shows there. */
internal object AdvicePicture {
    /**
     * @param grid in pixels of [f]
     * @param way see [BoardCover.way]
     * @param sp how many pixels are in one sp
     * @param opacity of our whole window
     */
    fun draw(f: Frame, grid: ChessGrid, way: List<Int>, sp: Float, opacity: Float = 0.8f): Frame {
        val image = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val dark = Color(30, 30, 30)
        fun stroke(width: Float) = BasicStroke(width * sp, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        fun frame(square: Int, color: Color) {
            val inset = BoardCover.FRAME_INSET * sp
            val corner = 2 * (grid.pitch * 0.12f - inset)
            val around = RoundRectangle2D.Float(
                grid.left + square % grid.size * grid.pitch + inset, grid.top + square / grid.size * grid.pitch + inset,
                grid.pitch - 2 * inset, grid.pitch - 2 * inset, corner, corner
            )
            g.color = dark
            g.stroke = stroke(BoardCover.FRAME_SHADOW)
            g.draw(around)
            g.color = color
            g.stroke = stroke(BoardCover.FRAME_WIDTH)
            g.draw(around)
        }
        fun arrow(from: Int, to: Int) {
            val dx = (to % grid.size - from % grid.size) * grid.pitch
            val dy = (to / grid.size - from / grid.size) * grid.pitch
            val whole = hypot(dx, dy)
            val c = dx / whole
            val s = dy / whole
            val length = whole - 2 * BoardCover.ASIDE * grid.pitch
            if (length < BoardCover.SHORTEST_ARROW * sp) return
            val x0 = grid.left + (from % grid.size + 0.5f) * grid.pitch + c * BoardCover.ASIDE * grid.pitch
            val y0 = grid.top + (from / grid.size + 0.5f) * grid.pitch + s * BoardCover.ASIDE * grid.pitch
            val path = Path2D.Float()
            fun at(distance: Float, side: Float) {
                val x = x0 + distance * c - side * sp * s
                val y = y0 + distance * s + side * sp * c
                if (path.currentPoint == null) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val neck = length - BoardCover.HEAD_LENGTH * sp
            at(0f, BoardCover.TAIL)
            at(neck, BoardCover.NECK)
            at(neck, BoardCover.HEAD)
            at(length, 0f)
            at(neck, -BoardCover.HEAD)
            at(neck, -BoardCover.NECK)
            at(0f, -BoardCover.TAIL)
            path.closePath()
            g.color = dark
            g.stroke = stroke(BoardCover.ARROW_SHADOW)
            g.draw(path)
            g.color = Color(25, 95, 255)
            g.fill(path)
        }
        frame(way.last(), Color(25, 95, 255))
        way.zipWithNext { a, b -> arrow(a, b) }
        frame(way.first(), Color(0, 190, 70))
        val over = image.getRGB(0, 0, f.width, f.height, null, 0, f.width)
        return Frame(f.width, f.height, IntArray(over.size) { i ->
            val a = (over[i] ushr 24) / 255f * opacity
            fun mix(part: (Int) -> Int) = (part(f.pixels[i]) * (1 - a) + part(over[i]) * a + 0.5f).toInt()
            argb(mix { it.red }, mix { it.green }, mix { it.blue })
        })
    }
}
