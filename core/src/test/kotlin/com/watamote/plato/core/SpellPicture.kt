package com.watamote.plato.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/** Draws the screen of Spelldown, [width] pixels wide. All the measures are those of a screen of 720 pixels. */
internal class SpellPicture(private val width: Int, private val height: Int = 1640, private val down: Int = 0) {
    private val image = BufferedImage(width, height * width / 720, BufferedImage.TYPE_INT_RGB)
    private val g = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        scale(width / 720.0, width / 720.0)
        color = ground
        fillRect(0, 0, 720, height)
    }

    /** @param selected the grid that the player touched, which makes the others darker; then [typed] is in its first empty row */
    fun grids(grids: List<List<SpellRow>>, selected: Int = -1, typed: String = ""): SpellPicture {
        for ((i, rows) in grids.withIndex()) {
            val dim = if (selected >= 0 && selected != i) 0.6f else 1f
            val x = if (i % 2 == 0) 57f else 367f
            val y = down + if (i < 2) 415f else 839f
            box(x, y, 295f, 409f, 32f, Color(28, 39, 45), dim)
            outline(x, y, 295f, 409f, 32f, if (selected == i) Color.WHITE else Color(90, 97, 108), dim, 3.5f)
            for (row in 0 until 6) {
                val top = y + 62.5f + row * 54.75f
                val made = rows.getOrNull(row)
                if (made != null) box(x + 4.5f - 9, top + 5, 14f, 40f, 7f, if (row % 2 == 0) Color(178, 110, 61) else Color(131, 103, 213), dim)
                for (k in 0 until 5) {
                    val left = x + 13.5f + k * 54.75f
                    if (made == null) {
                        outline(left + 1, top + 1, 47f, 47f, 5f, Color(122, 136, 142), dim, 2.5f)
                        if (selected == i && row == rows.size && k < typed.length) letter(typed[k], left + 24.5f, top + 24.5f, 22f, Color.WHITE, dim)
                        continue
                    }
                    val isGreen = made.colors ushr k and 1 != 0
                    val isYellow = made.colors ushr k and 32 != 0
                    box(left, top, 49f, 49f, 5f, if (isGreen) Color(55, 182, 155) else if (isYellow) Color(255, 202, 98) else gray, dim)
                    letter(made.word[k], left + 24.5f, top + 24.5f, 22f, if (isGreen) Color(10, 45, 38) else if (isYellow) Color(50, 36, 12) else Color.WHITE, dim)
                }
            }
        }
        return this
    }

    /** What the app draws around the grid to touch. */
    fun advice(grid: Int): SpellPicture {
        val x = if (grid % 2 == 0) 50f else 360f
        val y = down + if (grid < 2) 408f else 832f
        outline(x, y, 309f, 423f, 68f, Color(20, 20, 20), 1f, 10f)
        outline(x, y, 309f, 423f, 68f, Color(0, 190, 70), 1f, 7f)
        return this
    }

    fun scores(mine: Int, theirs: Int): SpellPicture {
        number(theirs, 95f - 17.5f * (theirs.toString().length - 1), Color(178, 110, 61))
        number(mine, 625f + 17.5f * (mine.toString().length - 1), Color(131, 103, 213))
        return this
    }

    private fun number(value: Int, middle: Float, color: Color) {
        val text = value.toString()
        for ((i, c) in text.withIndex()) glyph(OpenSans.BOLD[c - '0'], middle + (i - (text.length - 1) / 2f) * 35, down + 228f, 46f, color)
    }

    fun keyboard(rows: List<String>, color: Color = gray): SpellPicture {
        for ((i, row) in rows.withIndex()) {
            val y = down + 1263f + i * 89.5f
            val left = 360 - row.length * 68.7f / 2 + 4
            for ((k, c) in row.withIndex()) {
                box(left + k * 68.7f, y, 60f, 81f, 8f, color, 1f)
                letter(c, left + k * 68.7f + 30, y + 41, 24f, Color.WHITE, 1f)
            }
            if (i == 2) for (x in listOf(left - 99, left + row.length * 68.7f)) {
                box(x, y, 90f, 81f, 8f, color, 1f)
                letter('O', x + 35, y + 41, 17f, Color.WHITE, 1f)
                letter('K', x + 54, y + 41, 17f, Color.WHITE, 1f)
            }
        }
        return this
    }

    private fun mix(c: Color, dim: Float) = Color(
        (c.red * dim + ground.red * (1 - dim)).toInt(), (c.green * dim + ground.green * (1 - dim)).toInt(), (c.blue * dim + ground.blue * (1 - dim)).toInt()
    )

    private fun box(x: Float, y: Float, w: Float, h: Float, corner: Float, color: Color, dim: Float) {
        g.color = mix(color, dim)
        g.fill(RoundRectangle2D.Float(x, y, w, h, 2 * corner, 2 * corner))
    }

    private fun outline(x: Float, y: Float, w: Float, h: Float, corner: Float, color: Color, dim: Float, line: Float) {
        g.color = mix(color, dim)
        g.stroke = BasicStroke(line)
        g.draw(RoundRectangle2D.Float(x, y, w, h, 2 * corner, 2 * corner))
    }

    private fun letter(c: Char, x: Float, y: Float, size: Float, color: Color, dim: Float) {
        // This one goes below the line.
        val tail = if (c == 'Q') 0.28f * size else 0f
        glyph(OpenSansLetters.CAPITALS[(if (c == 'Ñ') 'N' else c) - 'A'], x, y + tail / 2, size + tail, mix(color, dim))
        if (c == 'Ñ') box(x - 0.25f * size, y - 0.75f * size, 0.5f * size, 0.13f * size, 0f, color, dim)
    }

    private fun glyph(cells: FloatArray, x: Float, y: Float, size: Float, color: Color) {
        val columns = cells.size / Ink.ROWS
        val picture = BufferedImage(columns + 2, Ink.ROWS + 2, BufferedImage.TYPE_INT_ARGB)
        // Those are centered around zero.
        for (i in cells.indices) {
            val ink = (cells[i] - cells.min()) / (cells.max() - cells.min())
            picture.setRGB(1 + i % columns, 1 + i / columns, ((ink * 255).toInt() shl 24) or (color.rgb and 0xFFFFFF))
        }
        for (i in 0 until picture.width * picture.height) {
            if (picture.getRGB(i % picture.width, i / picture.width) == 0) picture.setRGB(i % picture.width, i / picture.width, color.rgb and 0xFFFFFF)
        }
        val cell = size / Ink.ROWS.toDouble()
        g.drawImage(picture, AffineTransform(cell, 0.0, 0.0, cell, x - picture.width * cell / 2, y - picture.height * cell / 2), null)
    }

    fun frame() = Frame(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))

    private companion object {
        val ground = Color(19, 26, 32)
        val gray = Color(101, 112, 134)
    }
}
