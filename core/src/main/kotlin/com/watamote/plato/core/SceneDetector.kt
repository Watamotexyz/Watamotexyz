package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "À votre tour" is on screen, centered on ([x], [y]). [ballColor] is the player badge color,
 * which the ball shares.
 */
data class Turn(val ballColor: Int?, val x: Float, val y: Float)

/** What the ball rolls on; each has its own friction. */
enum class Ground { ICE, GRASS, OTHER }

class Scene(
    val width: Int,
    val height: Int,
    val arena: Blob,
    /** Brick: the ball bounces off like light off a mirror. */
    val walls: BooleanArray,
    /** Trees, presents, wheels, the other ball: touching them has an unknown effect. */
    val obstacles: BooleanArray,
    val water: BooleanArray,
    /** Index + 1 in [pushes] of the arrow carpet covering each pixel, or 0. */
    val carpets: ByteArray,
    /** Unit direction each arrow carpet pushes to; (0, 0) when it could not be read. */
    val pushes: List<Pt>,
    val portals: List<Pt>,
    val holes: List<Pt>,
    val ball: Pt?,
    val ballRadius: Float,
    /** Color of the detected ball's badge or tap, for later "is it still there" checks. */
    val ballColor: Int?,
    val ground: Ground
)

object SceneDetector {

    fun detectTurn(f: Frame): Turn? {
        val w = f.width
        val headerHeight = (f.height * 0.35f).toInt()
        val mask = BooleanArray(w * headerHeight) { Palette.isTurnPill(f.pixels[it]) }
        // Closing fills the white text; opening detaches the avatar ring that touches the pill.
        val solid = Grid.open(Grid.close(mask, w, headerHeight, 3), w, headerHeight, 4)
        val pill = Grid.blobs(solid, w, headerHeight, 300)
            .filter { it.width in 45..110 && it.height in 12..36 && it.fill >= 0.7f }
            .maxByOrNull { it.area } ?: return null
        // The badge sits up and to the right of the pill.
        val x = (pill.minX + pill.maxX + 1) / 2f
        val y = (pill.minY + pill.maxY + 1) / 2f
        val badge = medianColor(f, x.toInt() + 20, y.toInt() - 27, 9, minPixels = 20) {
            saturation(it) > 0.45f && brightness(it) > 0.45f
        }
        return Turn(badge, x, y)
    }

    /** The course is framed by brick: the largest brick region spanning most of the screen. */
    fun findArena(f: Frame): Blob? {
        val brick = BooleanArray(f.width * f.height) { Palette.isBrick(f.pixels[it]) }
        return Grid.blobs(Grid.close(brick, f.width, f.height, 2), f.width, f.height, 500)
            .filter { it.width >= f.width * 3 / 4 && it.height >= f.height / 4 }
            .maxByOrNull { it.area }
    }

    /** The "À vous de jouer !" bubble hides part of the course for a moment. */
    fun isAnnouncing(f: Frame, arena: Blob): Boolean {
        val w = f.width
        val top = (arena.minY - 50).coerceAtLeast(0)
        val h = arena.maxY - top
        val white = BooleanArray(w * h) {
            val c = f.pixels[top * w + it]
            minOf(c.red, c.green, c.blue) >= 248
        }
        return Grid.blobs(Grid.close(white, w, h, 3), w, h, 1200)
            .any { it.width >= 60 && it.height in 22..60 && it.fill >= 0.6f }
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
        val inside = inside(arena, w, h)
        val walls = findWalls(f, arena, inside)
        val holes = if (holeHint != null) listOf(snapHole(f, holeHint)) else findHoles(f, inside)

        var color = ballColor
        var ball: Pt? = null
        var radius = DEFAULT_BALL_RADIUS
        if (ballHint != null) {
            ball = snapBall(f, ballHint)
            color = medianColor(f, ball.x.toInt(), ball.y.toInt(), 4, minPixels = 5) {
                saturation(it) > 0.45f && !Palette.isFloor(it) && !Palette.isBallStar(it)
            } ?: ballColor
        } else if (ballColor != null) {
            findBall(f, inside, ballColor, holes)?.let {
                ball = it.center
                radius = sqrt(it.area / PI.toFloat()).coerceIn(5.5f, 6.5f)
            }
        }

        val water = BooleanArray(n)
        Grid.blobs(Grid.close(BooleanArray(n) { inside[it] && Palette.isWater(f.pixels[it]) }, w, h, 2), w, h, 80)
            .forEach { blob -> blob.pixels.forEach { water[it] = true } }

        val carpets = ByteArray(n)
        val pushes = findCarpets(f, inside, carpets)

        val common = commonColors(f, inside)
        val raw = BooleanArray(n) {
            inside[it] && !walls[it] && !water[it] &&
                !Palette.isFloor(f.pixels[it]) && !common[coarse(f.pixels[it])]
        }
        holes.forEach { clear(raw, w, h, it.x - 12, it.y - 30, it.x + 20, it.y + 12) }
        ball?.let { b ->
            clear(raw, w, h, b.x - radius - 4, b.y - radius - 4, b.x + radius + 4, b.y + radius + 4)
            // The strength label sits behind the ball while the player aims.
            AimReader.read(f, b)?.let { aim ->
                val lx = b.x - 18 * cos(aim.angle)
                val ly = b.y - 18 * sin(aim.angle)
                clear(raw, w, h, lx - 16, ly - 12, lx + 16, ly + 12)
            }
        }
        val obstacles = BooleanArray(n)
        val portals = ArrayList<Pt>()
        // Opening drops thin decorations (snowflakes, arrows, start-zone outline).
        for (blob in Grid.blobs(Grid.open(raw, w, h, 2), w, h, 50)) {
            if (isPortal(f, blob)) portals.add(blob.center)
            else blob.pixels.forEach { obstacles[it] = true }
        }

        return Scene(
            w, h, arena, walls, obstacles, water, carpets, pushes, portals, holes,
            ball, radius, color, groundAt(f, ball)
        )
    }

    /** Only the ball, much cheaper than [detect]; to know when it stops rolling. */
    fun locateBall(f: Frame, arena: Blob, color: Int): Pt? {
        val inside = inside(arena, f.width, f.height)
        return findBall(f, inside, color, if (isFlagLike(color)) findHoles(f, inside) else emptyList())?.center
    }

    /**
     * The same while the ball rolls, on a small part of the screen.
     * @param part what is in [area] of the whole frame
     */
    fun locateBall(part: Frame, area: Area, scene: Scene): Pt? {
        val color = scene.ballColor ?: return null
        val arena = scene.arena
        val inside = BooleanArray(part.width * part.height) {
            val x = it % part.width + area.left
            val y = it / part.width + area.top
            x > arena.minX && x < arena.maxX && y > arena.minY && y < arena.maxY
        }
        val ball = findBall(part, inside, color, scene.holes.map { Pt(it.x - area.left, it.y - area.top) }) ?: return null
        // Half a ball is not where the ball is.
        if (ball.minX == 0 || ball.minY == 0 || ball.maxX == part.width - 1 || ball.maxY == part.height - 1) return null
        return Pt(ball.center.x + area.left, ball.center.y + area.top)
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

    private fun inside(arena: Blob, w: Int, h: Int) = BooleanArray(w * h) {
        val x = it % w
        val y = it / w
        x > arena.minX && x < arena.maxX && y > arena.minY && y < arena.maxY
    }

    private fun findWalls(f: Frame, arena: Blob, inside: BooleanArray): BooleanArray {
        val w = f.width
        val h = f.height
        val walls = BooleanArray(w * h)
        // Only large brick regions are walls: flag poles and some sprites share the hue.
        Grid.blobs(Grid.close(BooleanArray(w * h) { inside[it] && Palette.isBrick(f.pixels[it]) }, w, h, 2), w, h, 150)
            .forEach { blob -> blob.pixels.forEach { walls[it] = true } }
        // The frame is complete even where a sign hangs over it.
        for (y in arena.minY..arena.maxY) for (x in arena.minX..arena.maxX) {
            if (x < arena.minX + FRAME || x > arena.maxX - FRAME || y < arena.minY + FRAME || y > arena.maxY - FRAME) {
                walls[y * w + x] = true
            }
        }
        return walls
    }

    private fun findBall(f: Frame, inside: BooleanArray, color: Int, holes: List<Pt>): Blob? {
        val w = f.width
        val h = f.height
        val body = BooleanArray(w * h) {
            val c = f.pixels[it]
            inside[it] && !Palette.isFloor(c) && !Palette.isBrick(c) && sameBallColor(c, color)
        }
        // The star rolls to the edge of the ball: without it the ball would look like a crescent.
        val near = Grid.dilate(body, w, h, 4)
        val mask = BooleanArray(w * h) { body[it] || near[it] && inside[it] && Palette.isBallStar(f.pixels[it]) }
        // A red player's ball could be confused with the hole flags; other colors cannot.
        val flags = if (isFlagLike(color)) holes else emptyList()
        return Grid.blobs(Grid.close(mask, w, h, 2), w, h, 60)
            .filter { b ->
                b.area <= 200 && b.width in 8..17 && b.height in 8..17 &&
                    b.width.toFloat() / b.height in 0.65f..1.5f && b.fill >= 0.6f &&
                    b.pixels.count { body[it] } >= 35 &&
                    flags.none { abs(b.center.x - it.x - 6) < 12 && b.center.y in it.y - 30..it.y - 8 }
            }
            .maxByOrNull { it.fill * 100 - abs(it.area - 113) * 0.3f }
    }

    private fun isFlagLike(color: Int) = sameBallColor(argb(220, 50, 40), color)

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

    /** Portals are rainbow swirls: a disk with most hues of the wheel. */
    private fun isPortal(f: Frame, b: Blob): Boolean {
        if (b.width !in 20..32 || b.height !in 20..32 || b.fill < 0.6f) return false
        val hues = IntArray(8)
        var vivid = 0
        for (i in b.pixels) {
            val c = f.pixels[i]
            if (saturation(c) < 0.55f || brightness(c) < 0.4f) continue
            hues[(hue(c) / 45f).toInt().coerceAtMost(7)]++
            vivid++
        }
        return vivid >= b.area * 0.7f && hues.count { it >= vivid * 0.04f } >= 5
    }

    /** Marks the arrow carpets in [out] and returns the direction of each. */
    private fun findCarpets(f: Frame, inside: BooleanArray, out: ByteArray): List<Pt> {
        val w = f.width
        val h = f.height
        val glyph = BooleanArray(w * h) { inside[it] && Palette.isArrowGlyph(f.pixels[it]) }
        val mask = BooleanArray(w * h) { glyph[it] || inside[it] && Palette.isArrowGround(f.pixels[it]) }
        val pushes = ArrayList<Pt>()
        // The start zone has the same green but no arrow glyphs.
        for (zone in Grid.blobs(Grid.close(mask, w, h, 2), w, h, 300)) {
            if (zone.pixels.count { glyph[it] } < 40 || pushes.size >= 100) continue
            val own = BooleanArray(w * h)
            zone.pixels.forEach { own[it] = glyph[it] }
            pushes.add(arrowDirection(Grid.blobs(own, w, h, 20), w))
            zone.pixels.forEach { out[it] = pushes.size.toByte() }
        }
        return pushes
    }

    /** The tail of an arrow is what lies furthest from its center of mass. */
    private fun arrowDirection(glyphs: List<Blob>, w: Int): Pt {
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (b in glyphs) {
            if (b.area > 80) continue
            var x3 = 0f
            var y3 = 0f
            for (i in b.pixels) {
                val dx = i % w + 0.5f - b.center.x
                val dy = i / w + 0.5f - b.center.y
                x3 += (dx * dx + dy * dy) * dx
                y3 += (dx * dx + dy * dy) * dy
            }
            val len = hypot(x3, y3)
            if (len < 1f) continue
            sumX -= x3 / len
            sumY -= y3 / len
            count++
        }
        val len = hypot(sumX, sumY)
        return if (count == 0 || len < 0.8f * count) Pt(0f, 0f) else Pt(sumX / len, sumY / len)
    }

    /** Colors covering a good part of the course are ground, whatever the theme of the map. */
    private fun commonColors(f: Frame, inside: BooleanArray): BooleanArray {
        val counts = IntArray(4096)
        var total = 0
        for (i in f.pixels.indices) if (inside[i]) {
            counts[coarse(f.pixels[i])]++
            total++
        }
        return BooleanArray(4096) { counts[it] > total * 0.03f }
    }

    private fun coarse(c: Int) = (c.red shr 4 shl 8) or (c.green shr 4 shl 4) or (c.blue shr 4)

    private fun groundAt(f: Frame, ball: Pt?): Ground {
        if (ball == null) return Ground.OTHER
        var ice = 0
        var grass = 0
        for (i in 0 until 32) {
            val a = i / 32f * 2f * PI.toFloat()
            val x = (ball.x + 14 * cos(a)).toInt().coerceIn(0, f.width - 1)
            val y = (ball.y + 14 * sin(a)).toInt().coerceIn(0, f.height - 1)
            val c = f.pixels[y * f.width + x]
            if (c.near(196, 227, 245, 60) || c.near(255, 255, 255, 40)) ice++
            if (c.near(133, 184, 21, 60)) grass++
        }
        // Half of the ring may be a wall or something else next to the ball.
        return if (ice >= 9 && ice >= grass) Ground.ICE else if (grass >= 9) Ground.GRASS else Ground.OTHER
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
            at((tap.x + 12 * cos(a)).toInt(), (tap.y + 12 * sin(a)).toInt())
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

    internal inline fun medianColor(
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
    private const val FRAME = 10 // brick frame thickness
}
