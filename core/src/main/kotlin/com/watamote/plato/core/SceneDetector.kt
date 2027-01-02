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

/** What the ball rolls on: each slows it down in its own way. What was learned is saved with these names. */
enum class Ground { ICE, GRASS, PINK, SAND, OTHER }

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
    /** The [Ground] at each pixel, by its number; under anything else, the closest one. */
    val grounds: ByteArray
) {
    fun groundAt(p: Pt) = Ground.values()[
        grounds[p.y.toInt().coerceIn(0, height - 1) * width + p.x.toInt().coerceIn(0, width - 1)].toInt()
    ]
}

object SceneDetector {

    /** The part of a screen where [detectTurn] looks: it can do with that alone. */
    fun header(width: Int, height: Int) = Area(0, 0, width, (height * 0.35f).toInt())

    /** @param headerHeight the height of [header] */
    fun detectTurn(f: Frame, headerHeight: Int = header(f.width, f.height).height): Turn? {
        // Nothing else there is as wide in this blue: the ring around the player's picture is not, and it can touch the pill.
        val pills = ArrayList<Pill>()
        val run = Run()
        for (y in 0 until headerHeight) {
            if (!run.find(f, y)) continue
            if (pills.lastOrNull()?.goesOn(run, y) != true) pills.add(Pill(y))
            pills.last().add(run, y)
        }
        val pill = pills.filter { it.isWhole(f) }.maxByOrNull { it.size } ?: return null
        val x = (pill.left + pill.right + 1) / 2f
        val y = (pill.top + pill.bottom + 1) / 2f
        // The badge sits up and to the right of the pill.
        val badge = medianColor(f, x.toInt() + 20, y.toInt() - 29, 9, minPixels = 20) {
            saturation(it) > 0.45f && brightness(it) > 0.45f
        }
        return Turn(badge, x, y)
    }

    private class Pill(val top: Int) {
        var left = Int.MAX_VALUE
            private set
        var right = -1
            private set
        var bottom = top
            private set
        private var blue = 0
        /** Width of the first row and of the last one. */
        private var first = 0
        private var last = 0

        /** A row or two can be spoiled. */
        fun goesOn(run: Run, y: Int) = y - bottom <= 3 && abs(run.from + run.to - left - right) <= 8

        fun add(run: Run, y: Int) {
            left = minOf(left, run.from)
            right = maxOf(right, run.to)
            bottom = y
            blue += run.blue
            last = run.to - run.from
            if (first == 0) first = last
        }

        val size get() = (right - left + 1) * (bottom - top + 1)

        /** Round on both sides, and not a part of something larger in this blue, such as a card. */
        fun isWhole(f: Frame) = right - left in 44..110 && bottom - top in 11..36 && blue >= 0.45f * size &&
            maxOf(first, last) <= right - left - 5 && ends(f, top - 4) && ends(f, bottom + 4)

        private fun ends(f: Frame, y: Int) = (left + 8..right - 8).count { Palette.isTurnPill(f.at(it, y)) } < 0.6f * (right - left - 15)
    }

    /** What is wide enough for the pill in a row of pixels: blue, with white text on it. */
    private class Run {
        var from = 0
            private set
        var to = 0
            private set
        var blue = 0
            private set

        fun find(f: Frame, y: Int): Boolean {
            val start = y * f.width
            var some = 0
            for (x in 0 until f.width step 3) if (Palette.isTurnPill(f.pixels[start + x])) some++
            if (some < 3) return false
            var x = 0
            while (x < f.width) {
                if (!Palette.isTurnPill(f.pixels[start + x])) {
                    x++
                    continue
                }
                from = x
                to = x
                blue = 0
                var odd = 0
                while (x < f.width && x - to <= LONGEST_TEXT && odd < 3) {
                    val c = f.pixels[start + x]
                    if (Palette.isTurnPill(c)) {
                        blue++
                        to = x
                        odd = 0
                    } else if (Palette.isPillText(c)) odd = 0 else odd++
                    x++
                }
                if (to - from in 38..112 && blue >= 8) return true
                x = to + 1
            }
            return false
        }
    }

    /** The course is framed by brick: the largest brick region spanning most of the screen. */
    fun findArena(f: Frame): Blob? {
        val brick = BooleanArray(f.width * f.height) { Palette.isBrick(f.pixels[it]) }
        val regions = Grid.closedBlobs(brick, f.width, f.height, 2, 500)
        val largest = regions.filter { it.width >= f.width * 3 / 4 && it.height >= f.height / 4 }.maxByOrNull { it.area } ?: return null
        // Something drawn over the frame can cut it: both parts have the same top, or the same bottom.
        val parts = regions.filter {
            it === largest || (it.minX < largest.minX || it.maxX > largest.maxX) && it.height > FRAME &&
                (abs(it.minY - largest.minY) <= 1 || abs(it.maxY - largest.maxY) <= 1)
        }
        if (parts.size == 1) return largest
        val pixels = IntArray(parts.sumOf { it.area })
        var n = 0
        for (part in parts) {
            part.pixels.copyInto(pixels, n)
            n += part.area
        }
        return Blob(pixels, parts.minOf { it.minX }, parts.minOf { it.minY }, parts.maxOf { it.maxX }, parts.maxOf { it.maxY }, largest.center)
    }

    /** The "À vous de jouer !" bubble hides part of the course for a moment. */
    fun isAnnouncing(f: Frame, arena: Blob) = findBubble(f, arena) != null

    /**
     * The course as it is under the "À vous de jouer !" bubble, which comes with a glow around the ball.
     * @param before the same screen a moment earlier
     * @return null when that was another course
     */
    fun withoutBubble(f: Frame, before: Frame, arena: Blob, ball: Pt): Frame? {
        val bubble = findBubble(f, arena) ?: return f
        val x = ball.x.toInt()
        val y = ball.y.toInt()
        // The letters are wider than the bubble while it grows.
        val hidden = Area(
            (minOf(bubble.left, x - 24) - 24).coerceAtLeast(0), (minOf(bubble.top, y) - 12).coerceAtLeast(0),
            (maxOf(bubble.right, x + 24) + 24).coerceAtMost(f.width), (maxOf(bubble.bottom, y) + 24).coerceAtMost(f.height)
        )
        var same = 0
        var seen = 0
        for (row in arena.minY..arena.maxY step 7) for (column in arena.minX..arena.maxX step 7) {
            if (column in hidden.left until hidden.right && row in hidden.top until hidden.bottom) continue
            seen++
            if (f.at(column, row).near(before.at(column, row), 40)) same++
        }
        if (same < seen * 0.95f) return null

        val pixels = f.pixels.copyOf()
        for (row in hidden.top until hidden.bottom) {
            val start = row * f.width
            before.pixels.copyInto(pixels, start + hidden.left, start + hidden.left, start + hidden.right)
        }
        return Frame(f.width, f.height, pixels)
    }

    private fun findBubble(f: Frame, arena: Blob): Area? {
        val w = f.width
        val top = (arena.minY - 50).coerceAtLeast(0)
        val h = arena.maxY - top
        val white = BooleanArray(w * h) {
            val c = f.pixels[top * w + it]
            minOf(c.red, c.green, c.blue) >= 248
        }
        return Grid.closedBlobs(white, w, h, 3, 1200)
            .firstOrNull { it.width >= 60 && it.height in 22..60 && it.fill >= 0.6f }
            ?.let { Area(it.minX, top + it.minY, it.maxX + 1, top + it.maxY + 1) }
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
        val foundHoles = Parallel.start { if (holeHint != null) listOf(snapHole(f, holeHint)) else findHoles(f, inside) }

        var color = ballColor
        var ball: Pt? = null
        var radius = DEFAULT_BALL_RADIUS
        if (ballHint != null) {
            ball = snapBall(f, ballHint)
            color = medianColor(f, ball.x.toInt(), ball.y.toInt(), 4, minPixels = 5) {
                saturation(it) > 0.45f && !Palette.isFloor(it) && !Palette.isBallStar(it)
            } ?: ballColor
        } else if (ballColor != null) {
            findBall(f, inside, ballColor, foundHoles)?.let {
                ball = it.center
                radius = sqrt(it.area / PI.toFloat()).coerceIn(5.5f, 6.5f)
            }
        }

        return describe(ball?.let { withoutHalo(f, it) } ?: f, arena, inside, foundHoles.value, ball, radius, color)
    }

    private fun describe(
        f: Frame, arena: Blob, inside: BooleanArray, holes: List<Pt>, ball: Pt?, radius: Float, color: Int?
    ): Scene {
        val w = f.width
        val h = f.height
        val n = w * h
        val carpets = ByteArray(n)
        val foundPushes = Parallel.start { findCarpets(f, inside, carpets) }
        val foundColors = Parallel.start { commonColors(f, inside) }
        val walls = findWalls(f, arena, inside)
        val common = foundColors.value
        val surfaces = surfaces(f, inside, walls, common)
        val water = BooleanArray(n) { surfaces[it] == WATER }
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
        for (blob in Grid.openBlobs(raw, w, h, 2, 50)) {
            if (isPortal(f, blob)) portals.add(blob.center)
            else blob.pixels.forEach { obstacles[it] = true }
        }

        val grounds = ByteArray(n) { if (surfaces[it] in 0 until WATER) surfaces[it] else Ground.OTHER.ordinal.toByte() }
        return Scene(w, h, arena, walls, obstacles, water, carpets, foundPushes.value, portals, holes, ball, radius, color, grounds)
    }

    /**
     * What is at each pixel of the course: a [Ground] by its number, or [WATER]. What cannot be told from
     * its color is like what is next to it: marks on the ice, foam on the river, trees...
     */
    private fun surfaces(f: Frame, inside: BooleanArray, walls: BooleanArray, common: BooleanArray): ByteArray {
        val w = f.width
        val h = f.height
        val kinds = ColorMemo { c ->
            if (Palette.isWater(c)) WATER.toInt()
            else Palette.groundOf(c)?.ordinal ?: when {
                Palette.isWhite(c) || !common[coarse(c)] -> UNCLEAR.toInt()
                Palette.isSand(c) -> Ground.SAND.ordinal
                else -> Ground.OTHER.ordinal
            }
        }
        val found = ByteArray(w * h) { if (!inside[it] || walls[it]) NOTHING else kinds[f.pixels[it]].toByte() }
        val isThere = BooleanArray(WATER + 1)
        for (kind in found) if (kind >= 0) isThere[kind.toInt()] = true
        // Thin lines are where two other colors meet, and small spots only decoration.
        val spots = Parallel.map(isThere.size) { kind ->
            if (!isThere[kind]) emptyList() else Grid.openBlobs(BooleanArray(w * h) { found[it] == kind.toByte() }, w, h, 1, SPOT)
        }
        for (i in found.indices) if (found[i] >= 0) found[i] = UNCLEAR
        val queue = IntArray(w * h)
        var tail = 0
        for ((kind, blobs) in spots.withIndex()) for (blob in blobs) for (i in blob.pixels) {
            found[i] = kind.toByte()
            queue[tail++] = i
        }
        // From there, everything around in all directions at the same pace.
        var head = 0
        while (head < tail) {
            val i = queue[head++]
            fun visit(j: Int) {
                if (found[j] != UNCLEAR) return
                found[j] = found[i]
                queue[tail++] = j
            }
            if (i % w > 0) visit(i - 1)
            if (i % w < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < w * (h - 1)) visit(i + w)
        }
        // Foam can go from one bank to the other: it is no bridge.
        if (WATER in found) for (foam in Grid.blobs(BooleanArray(w * h) { inside[it] && Palette.isWhite(f.pixels[it]) }, w, h)) {
            if (foam.pixels.count { found[it] == WATER } > 0.3f * foam.area) for (i in foam.pixels) if (!walls[i]) found[i] = WATER
        }
        return found
    }

    /**
     * While it is my turn, the game draws a white circle and a yellow glow around the ball. That hides
     * a part of the course, or looks like an obstacle that is not there.
     * @return the frame itself when there is nothing around the ball
     */
    internal fun withoutHalo(f: Frame, ball: Pt): Frame {
        var seen = 0
        var lit = 0
        for (i in 0 until 72) {
            val a = i * 2 * PI.toFloat() / 72
            val x = (ball.x + HALO_CIRCLE * cos(a)).toInt()
            val y = (ball.y + HALO_CIRCLE * sin(a)).toInt()
            if (x !in 0 until f.width || y !in 0 until f.height) continue
            val c = f.pixels[y * f.width + x]
            seen++
            if (c.red >= 232 && c.green >= 220 && c.blue >= 120) lit++
        }
        if (lit < seen * 0.7f) return f

        val out = Frame(f.width, f.height, f.pixels.copyOf())
        val left = (ball.x - HALO.size / 2f).toInt().coerceAtLeast(0)
        val right = (ball.x + HALO.size / 2f).toInt().coerceAtMost(f.width - 1)
        val top = (ball.y - HALO.size / 2f).toInt().coerceAtLeast(0)
        val bottom = (ball.y + HALO.size / 2f).toInt().coerceAtMost(f.height - 1)
        /** The color under the glow at a distance from the ball. */
        fun under(c: Int, r: Float): Int {
            val at = (2 * r).toInt().coerceIn(0, HALO.size - 2)
            val glow = HALO[at] + (HALO[at + 1] - HALO[at]) * (2 * r - at).coerceIn(0f, 1f)
            fun part(value: Int, yellow: Int) = ((value - glow * yellow) / (1 - glow)).toInt().coerceIn(0, 255)
            return argb(part(c.red, 255), part(c.green, 241), part(c.blue, 78))
        }
        for (y in top..bottom) for (x in left..right) {
            val dx = x + 0.5f - ball.x
            val dy = y + 0.5f - ball.y
            val r = hypot(dx, dy)
            if (r < 9f || r >= HALO.size / 2f) continue
            out.pixels[y * f.width + x] = if (r < HALO_INSIDE || r > HALO_OUTSIDE) under(f.pixels[y * f.width + x], r) else {
                // Nothing can be seen through the circle: it looks like what is on the closest side of it.
                val side = if (r < HALO_CIRCLE) HALO_INSIDE - 0.7f else HALO_OUTSIDE + 0.7f
                under(f.at((ball.x + dx / r * side).toInt(), (ball.y + dy / r * side).toInt()), side)
            }
        }
        return out
    }

    /** Only the ball, much cheaper than [detect]; to know when it stops rolling. */
    fun locateBall(f: Frame, arena: Blob, color: Int): Pt? {
        val inside = inside(arena, f.width, f.height)
        return findBall(f, inside, color, lazy { findHoles(f, inside) })?.center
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
        val ball = findBall(part, inside, color, lazy { scene.holes.map { Pt(it.x - area.left, it.y - area.top) } }) ?: return null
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
        Grid.closedBlobs(BooleanArray(w * h) { inside[it] && Palette.isBrick(f.pixels[it]) }, w, h, 2, 150)
            .forEach { blob -> blob.pixels.forEach { walls[it] = true } }
        // The frame is complete even where a sign hangs over it.
        for (y in arena.minY..arena.maxY) for (x in arena.minX..arena.maxX) {
            if (x < arena.minX + FRAME || x > arena.maxX - FRAME || y < arena.minY + FRAME || y > arena.maxY - FRAME) {
                walls[y * w + x] = true
            }
        }
        return walls
    }

    private fun findBall(f: Frame, inside: BooleanArray, color: Int, holes: Lazy<List<Pt>>): Blob? {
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
        val flags = if (isFlagLike(color)) holes.value else emptyList()
        return Grid.closedBlobs(mask, w, h, 2, 60)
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
        return Grid.closedBlobs(dark, w, h, 3, 90)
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
        // The start zone has the same green but no arrow glyphs, and so has the edge of the grass.
        for (zone in Grid.closedBlobs(mask, w, h, 2, 300)) {
            if (zone.pixels.count { glyph[it] } < 40 || pushes.size >= 100 || !isWide(zone, w)) continue
            val own = BooleanArray(w * h)
            zone.pixels.forEach { own[it] = glyph[it] }
            pushes.add(arrowDirection(Grid.blobs(own, w, h, 20), w))
            zone.pixels.forEach { out[it] = pushes.size.toByte() }
        }
        return pushes
    }

    /** Whether it is a surface, and not lines. */
    private fun isWide(zone: Blob, w: Int): Boolean {
        val reach = 3
        if (zone.width <= 2 * reach || zone.height <= 2 * reach) return false
        val own = BooleanArray(zone.width * zone.height)
        for (i in zone.pixels) own[(i / w - zone.minY) * zone.width + i % w - zone.minX] = true
        var within = 0
        for (i in zone.pixels) {
            val x = i % w - zone.minX
            val y = i / w - zone.minY
            if (x < reach || y < reach || x >= zone.width - reach || y >= zone.height - reach) continue
            val at = y * zone.width + x
            if (own[at - reach] && own[at + reach] && own[at - reach * zone.width] && own[at + reach * zone.width]) within++
        }
        return within > 0.3f * zone.area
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
    /** "votre" is all white in some rows. */
    private const val LONGEST_TEXT = 40

    /** After the numbers of all kinds of [Ground]. */
    private val WATER = Ground.values().size.toByte()
    private const val UNCLEAR: Byte = -1
    private const val NOTHING: Byte = -2
    /** Pixels. */
    private const val SPOT = 80

    /** Radius of the white circle around the ball, and where it begins and ends. */
    private const val HALO_CIRCLE = 16.7f
    private const val HALO_INSIDE = 14.6f
    private const val HALO_OUTSIDE = 19.4f
    /** How opaque the yellow glow is every half pixel, from the center of the ball on; the circle left out. */
    private val HALO = FloatArray(52).also {
        val inside = floatArrayOf(0.05f, 0.08f, 0.11f, 0.14f, 0.17f, 0.21f, 0.25f, 0.29f, 0.32f, 0.37f)
        val outside = floatArrayOf(0.35f, 0.33f, 0.29f, 0.25f, 0.2f, 0.15f, 0.115f, 0.085f, 0.055f, 0.035f, 0.02f, 0.01f)
        inside.copyInto(it, 20) // from 10 pixels on
        outside.copyInto(it, 38) // from 19 pixels on
    }
}
