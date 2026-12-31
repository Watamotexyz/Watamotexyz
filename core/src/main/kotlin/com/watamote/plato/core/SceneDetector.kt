package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** "À votre tour" is on screen. [ballColor] is the player badge color, which the ball shares. */
data class Turn(val ballColor: Int?)

class Scene(
    val width: Int,
    val height: Int,
    val arena: Blob,
    val walls: BooleanArray,
    val obstacles: BooleanArray,
    val water: BooleanArray,
    val arrows: BooleanArray,
    val holes: List<Pt>,
    val ball: Pt?,
    val ballRadius: Float,
    /** Color of the detected ball's badge or tap, for later "is it still there" checks. */
    val ballColor: Int?
)

object SceneDetector {

    fun detectTurn(f: Frame): Turn? {
        val w = f.width
        val headerHeight = (f.height * 0.35f).toInt()
        val mask = BooleanArray(w * headerHeight) { Palette.isTurnPill(f.pixels[it]) }
        // Closing fills the white text; opening detaches the avatar ring that touches the pill.
        val solid = Grid.open(Grid.close(mask, w, headerHeight, 3), w, headerHeight, 4)
        val pill = Grid.blobs(solid, w, headerHeight, 300)
            .filter { it.width in 45..110 && it.height in 12..30 && it.fill >= 0.7f }
            .maxByOrNull { it.area } ?: return null
        // The badge sits up and to the right of the pill.
        val bx = (pill.minX + pill.maxX) / 2 + 20
        val by = (pill.minY + pill.maxY) / 2 - 27
        return Turn(medianColor(f, bx, by, 9, minPixels = 20) { saturation(it) > 0.45f && brightness(it) > 0.45f })
    }

    /** The course is framed by brick: the largest brick region spanning most of the screen. */
    fun findArena(f: Frame): Blob? {
        val brick = BooleanArray(f.width * f.height) { Palette.isBrick(f.pixels[it]) }
        return Grid.blobs(Grid.close(brick, f.width, f.height, 2), f.width, f.height, 500)
            .filter { it.width >= f.width * 3 / 4 && it.height >= f.height / 4 }
            .maxByOrNull { it.area }
    }

    /**
     * @param ballColor badge color of the player, to find the ball by itself
     * @param ballHint where the user tapped the ball, when it could not be found
     * @param holeHint where the user tapped the hole, when it could not be found
     */
    fun detect(f: Frame, ballColor: Int?, ballHint: Pt? = null, holeHint: Pt? = null): Scene? {
        val w = f.width
        val h = f.height
        val n = w * h
        val arena = findArena(f) ?: return null
        val inside = BooleanArray(n) {
            val x = it % w
            val y = it / w
            x > arena.minX && x < arena.maxX && y > arena.minY && y < arena.maxY
        }
        // Only large brick regions are walls: flag poles and some sprites share the hue.
        val walls = BooleanArray(n)
        Grid.blobs(Grid.close(BooleanArray(n) { inside[it] && Palette.isBrick(f.pixels[it]) }, w, h, 2), w, h, 150)
            .forEach { blob -> blob.pixels.forEach { walls[it] = true } }

        val holes = if (holeHint != null) listOf(snapHole(f, holeHint)) else findHoles(f, inside)

        var color = ballColor
        var ball: Pt? = null
        var radius = DEFAULT_BALL_RADIUS
        if (ballHint != null) {
            ball = snapBall(f, ballHint)
            color = medianColor(f, ball.x.toInt(), ball.y.toInt(), 4, minPixels = 5) {
                saturation(it) > 0.45f && !Palette.isFloor(it) && hue(it) !in 45f..70f // skip the yellow star
            } ?: ballColor
        } else if (ballColor != null) {
            findBall(f, inside, ballColor, holes)?.let {
                ball = it.center
                radius = sqrt(it.area / PI.toFloat()).coerceIn(5f, 7f)
            }
        }

        val water = BooleanArray(n)
        Grid.blobs(Grid.close(BooleanArray(n) { inside[it] && Palette.isWater(f.pixels[it]) }, w, h, 2), w, h, 80)
            .forEach { blob -> blob.pixels.forEach { water[it] = true } }

        val arrows = findArrowZones(f, inside)

        val raw = BooleanArray(n) {
            inside[it] && !walls[it] && !water[it] && !Palette.isFloor(f.pixels[it])
        }
        holes.forEach { clear(raw, w, h, it.x - 12, it.y - 30, it.x + 20, it.y + 12) }
        ball?.let { clear(raw, w, h, it.x - radius - 4, it.y - radius - 4, it.x + radius + 4, it.y + radius + 4) }
        val obstacles = BooleanArray(n)
        // Opening drops thin decorations (snowflakes, arrows, start-zone outline).
        Grid.blobs(Grid.open(raw, w, h, 2), w, h, 50)
            .forEach { blob -> blob.pixels.forEach { obstacles[it] = true } }

        return Scene(w, h, arena, walls, obstacles, water, arrows, holes, ball, radius, color)
    }

    fun sameBallColor(c: Int, reference: Int): Boolean {
        if (saturation(c) < 0.45f || brightness(c) < 0.45f) return false
        val d = abs(hue(c) - hue(reference))
        return minOf(d, 360f - d) <= 14f
    }

    fun isBallAt(f: Frame, p: Pt, color: Int): Boolean {
        var count = 0
        for (y in p.y.toInt() - 6..p.y.toInt() + 6) for (x in p.x.toInt() - 6..p.x.toInt() + 6) {
            if (x in 0 until f.width && y in 0 until f.height && sameBallColor(f.pixels[y * f.width + x], color)) count++
        }
        return count >= 15
    }

    private fun findBall(f: Frame, inside: BooleanArray, color: Int, holes: List<Pt>): Blob? {
        val w = f.width
        val h = f.height
        val mask = BooleanArray(w * h) {
            val c = f.pixels[it]
            inside[it] && !Palette.isFloor(c) && !Palette.isBrick(c) && sameBallColor(c, color)
        }
        // A red player's ball could be confused with the hole flags; other colors cannot.
        val flags = if (sameBallColor(argb(220, 50, 40), color)) holes else emptyList()
        // Closing fills the star printed on the ball.
        return Grid.blobs(Grid.close(mask, w, h, 3), w, h, 45)
            .filter { b ->
                b.area <= 260 && b.width in 8..20 && b.height in 8..20 &&
                    b.width.toFloat() / b.height in 0.65f..1.5f && b.fill >= 0.55f &&
                    flags.none { abs(b.center.x - it.x - 6) < 12 && b.center.y in it.y - 30..it.y - 8 }
            }
            .maxByOrNull { it.fill * 100 - abs(it.area - 130) * 0.2f }
    }

    private fun findHoles(f: Frame, inside: BooleanArray): List<Pt> {
        val w = f.width
        val h = f.height
        val dark = BooleanArray(w * h) { inside[it] && Palette.isHole(f.pixels[it]) }
        // The flag pole cuts the hole in two halves; closing joins them.
        return Grid.blobs(Grid.close(dark, w, h, 3), w, h, 90)
            .filter {
                it.area <= 420 && it.width in 11..24 && it.height in 11..24 &&
                    it.width.toFloat() / it.height in 0.7f..1.4f && it.fill >= 0.6f && hasFlag(f, it.center)
            }
            .map { it.center }
    }

    private fun hasFlag(f: Frame, hole: Pt): Boolean {
        var count = 0
        for (y in hole.y.toInt() - 30..hole.y.toInt() - 5) for (x in hole.x.toInt() - 2..hole.x.toInt() + 18) {
            if (x in 0 until f.width && y in 0 until f.height && Palette.isFlag(f.pixels[y * f.width + x])) count++
        }
        return count >= 8
    }

    private fun findArrowZones(f: Frame, inside: BooleanArray): BooleanArray {
        val w = f.width
        val h = f.height
        val mask = BooleanArray(w * h) {
            inside[it] && (Palette.isArrowGround(f.pixels[it]) || Palette.isArrowGlyph(f.pixels[it]))
        }
        val out = BooleanArray(w * h)
        // The start zone has the same green but no arrow glyphs.
        Grid.blobs(Grid.close(mask, w, h, 2), w, h, 300)
            .filter { blob -> blob.pixels.count { Palette.isArrowGlyph(f.pixels[it]) } >= 40 }
            .forEach { blob -> blob.pixels.forEach { out[it] = true } }
        return out
    }

    private fun snapHole(f: Frame, tap: Pt): Pt {
        var sx = 0f
        var sy = 0f
        var count = 0
        for (y in tap.y.toInt() - 15..tap.y.toInt() + 15) for (x in tap.x.toInt() - 15..tap.x.toInt() + 15) {
            if (x in 0 until f.width && y in 0 until f.height && Palette.isHole(f.pixels[y * f.width + x])) {
                sx += x + 0.5f
                sy += y + 0.5f
                count++
            }
        }
        return if (count >= 25) Pt(sx / count, sy / count) else tap
    }

    /** Mean-shift from the tap toward pixels that differ from the surrounding ground. */
    private fun snapBall(f: Frame, tap: Pt): Pt {
        fun at(x: Int, y: Int) = f.pixels[y.coerceIn(0, f.height - 1) * f.width + x.coerceIn(0, f.width - 1)]
        val ring = (0 until 24).map {
            val a = it / 24f * 2f * PI.toFloat()
            at((tap.x + 12 * kotlin.math.cos(a)).toInt(), (tap.y + 12 * kotlin.math.sin(a)).toInt())
        }
        val bgR = ring.map { it.red }.sorted()[12]
        val bgG = ring.map { it.green }.sorted()[12]
        val bgB = ring.map { it.blue }.sorted()[12]
        var cx = tap.x
        var cy = tap.y
        repeat(6) {
            var sx = 0f
            var sy = 0f
            var count = 0
            for (dy in -8..8) for (dx in -8..8) {
                if (dx * dx + dy * dy > 64) continue
                if (!at(cx.toInt() + dx, cy.toInt() + dy).near(bgR, bgG, bgB, 90)) {
                    sx += dx
                    sy += dy
                    count++
                }
            }
            if (count < 10) return tap
            cx += sx / count
            cy += sy / count
        }
        return if (hypot(cx - tap.x, cy - tap.y) <= 15f) Pt(cx, cy) else tap
    }

    private inline fun medianColor(
        f: Frame, cx: Int, cy: Int, radius: Int, minPixels: Int, accept: (Int) -> Boolean
    ): Int? {
        val picked = ArrayList<Int>()
        for (y in cy - radius..cy + radius) for (x in cx - radius..cx + radius) {
            if (x !in 0 until f.width || y !in 0 until f.height) continue
            val c = f.pixels[y * f.width + x]
            if (accept(c)) picked.add(c)
        }
        if (picked.size < minPixels) return null
        val mid = picked.size / 2
        return argb(
            picked.map { it.red }.sorted()[mid],
            picked.map { it.green }.sorted()[mid],
            picked.map { it.blue }.sorted()[mid]
        )
    }

    private fun clear(mask: BooleanArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        for (y in y0.toInt().coerceAtLeast(0)..y1.toInt().coerceAtMost(h - 1)) {
            for (x in x0.toInt().coerceAtLeast(0)..x1.toInt().coerceAtMost(w - 1)) mask[y * w + x] = false
        }
    }

    const val DEFAULT_BALL_RADIUS = 6f
}
