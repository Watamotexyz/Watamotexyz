package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Reads made-up games, from the first tile to the last one. */
class DominoDetectorTest {
    private val skins = listOf(
        DominoPicture.Skin(), DominoPicture.Skin(back = 0x2f6b3a, board = 0x3a8049, hand = 0x24552d, tile = 0xf6ecd2, pips = 0x3a2010),
        DominoPicture.Skin(back = 0x5a2f6b, board = 0x6d3a80, hand = 0x45245a, tile = 0xe8f4ff, pips = 0x10206a, theirs = 0xd8d0ef),
        DominoPicture.Skin(back = 0x4a4a4a, board = 0x5c5c5c, hand = 0x383838)
    )
    private val sizes = listOf(Triple(720, 1640, 318f), Triple(1080, 2400, 300f), Triple(1440, 3120, 290f), Triple(1080, 2160, 275f))

    private fun read(p: Frame): DominoSight? {
        val small = Frame.downscale(p.pixels, p.width, p.height)
        val board = DominoDetector.findBoard(small) ?: return null
        return DominoDetector.read(p, board.scaled(p.width / small.width.toFloat()))
    }

    private class Seen(var pictures: Int = 0, var unread: Int = 0, var knownMode: Int = 0, var lacks: Int = 0)

    /** Plays one round, looks at each of my turns, and checks all that is understood. */
    private fun follow(seed: Int, isFives: Boolean, isBlocked: Boolean, seen: Seen) {
        val random = Random(seed)
        val tiles = (0 until Domino.TILES).shuffled(random)
        val r = DominoRound(isFives, 100)
        for (i in 0 until 14) r.hands[i / 7] = r.hands[i / 7] or (1 shl tiles[i])
        if (!isBlocked) for (i in 14 until 28) r.stock[r.stockEnd++] = tiles[i]
        r.turn = random.nextInt(2)
        val layout = DominoLayout(random, 3.5f + 3 * random.nextFloat())
        // It starts with the wrong idea.
        val tracker = DominoTracker(isFives = !isFives)
        // This one is right from the start, but does not see everything.
        val other = DominoTracker(isFives)
        val (width, height, top) = sizes[seed % sizes.size]
        val moves = IntArray(200)
        while (!r.isOver) {
            if (r.turn == 0 && !layout.isMessy) {
                val hand = Domino.tiles(r.hands[0]).shuffled(random)
                val bright = r.hands[0] and r.chain.playable(isFives)
                val boneyard = r.stockEnd - r.stockAt
                val theirs = Integer.bitCount(r.hands[1])
                val picture = DominoPicture(
                    hand, bright, layout.tiles, theirs, boneyard, r.scores.toList() + 100, width = width, height = height, top = top, skin = skins[seed / 4 % skins.size]
                ).draw()
                val s = read(picture)
                val name = "round $seed, ${layout.tiles.size} tiles on the board"
                seen.pictures++
                if (s == null || theirs <= 9 && !s.isWhole) {
                    seen.unread++
                    if (System.getProperty("plato.show") != null) {
                        println("$name: ${s?.run { "$hand ${line.tiles} $theirs $boneyard" }}")
                        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(width, height, 1).also { it.setRGB(0, 0, width, height, picture.pixels, 0, width) }, "png", java.io.File(System.getProperty("java.io.tmpdir"), "domino-$seed-${layout.tiles.size}.png"))
                    }
                } else {
                    assertEquals(name, hand, s.hand.map { it.number })
                    assertEquals(name, bright, s.bright)
                    assertEquals(name, r.played, s.line.mask)
                    assertEquals(name, boneyard, s.boneyard)
                    assertEquals(name, r.scores.toList() + 100, s.scores)
                    if (theirs <= 9) assertEquals(name, theirs, s.theirs)
                    if (random.nextInt(3) > 0) {
                        val state = other.update(s)
                        assertNotNull(name, state)
                        assertEquals(name, isFives, other.isFives)
                        checkLacks(name, state!!, r, seen)
                    }
                    val state = tracker.update(s)
                    // Only the wrong way to play can make it doubt.
                    if (tracker.isFives == isFives) {
                        seen.knownMode++
                        assertNotNull(name, state)
                    }
                    if (state != null && tracker.isFives == isFives && s.isWhole) {
                        assertEquals(name, bright, state.chain.playable(isFives) and state.hand)
                        checkLacks(name, state, r, seen)
                        if (isFives) assertEquals(name, r.chain.sum, state.chain.sum)
                        for (i in 0 until r.moves(moves)) checkPlace(name, s, moves[i] shr 2, moves[i] and 3, state, tracker.spinner.takeIf { isFives })
                    }
                }
            }
            val move = moves[random.nextInt(r.moves(moves))]
            layout.play(move shr 2, move and 3)
            r.play(move)
        }
    }

    private fun checkLacks(name: String, state: DominoState, r: DominoRound, seen: Seen) {
        for (lack in state.lacks) {
            seen.lacks++
            assertTrue("$name: they lack ${lack.values}", Integer.bitCount(r.hands[1] and lack.allowed) >= lack.count)
        }
    }

    /** The advice shows a place on the board or just at its edge, next to the right tile, and never over the others. */
    private fun checkPlace(name: String, s: DominoSight, tile: Int, end: Int, state: DominoState, spinner: Int?) {
        // The same end is not always the same one here.
        val value = state.chain.at(end, state.isFives)
        if (value == DominoChain.NONE || value != Domino.low(tile) && value != Domino.high(tile)) return
        val a = s.line.place(tile, end, spinner, s.board)
        // A double across the end of a line that follows the edge sticks out by half a tile, and no more.
        val over = (s.line.tiles.firstOrNull()?.thickness ?: 0f) / 2 + 1
        val all = Area(
            (52 * s.board.unit - over).toInt(), (s.board.top - over).toInt(), (669 * s.board.unit + over).toInt(), (s.board.bottom + over).toInt()
        )
        assertTrue(name, a.left >= all.left && a.right <= all.right && a.top >= all.top && a.bottom <= all.bottom)
        val isTile = maxOf(a.width, a.height) > 1.8f * minOf(a.width, a.height)
        val under = s.line.tiles.filter { it.area.left < a.right && it.area.right > a.left && it.area.top < a.bottom && it.area.bottom > a.top }
        if (isTile) assertTrue(name, under.isEmpty()) else assertTrue(name, under.any { value == it.first || value == it.second })
    }

    private fun check(isFives: Boolean, isBlocked: Boolean, from: Int) {
        val seen = Seen()
        for (seed in from until from + 40) follow(seed, isFives, isBlocked, seen)
        println("${if (isFives) "fives" else if (isBlocked) "block" else "draw"}: ${seen.pictures} pictures, ${seen.unread} not read, mode known in ${seen.knownMode}, ${seen.lacks} things that they lack")
        assertTrue(seen.unread <= seen.pictures / 100)
        assertTrue(seen.lacks > 0)
    }

    @Test
    fun draw() = check(isFives = false, isBlocked = false, from = 0)

    @Test
    fun block() = check(isFives = false, isBlocked = true, from = 100)

    @Test
    fun fives() = check(isFives = true, isBlocked = false, from = 200)

    @Test
    fun theirTurn() {
        val p = DominoPicture(listOf(3, 9), 0, emptyList(), 7, 12, isMyTurn = false).draw()
        val board = DominoDetector.findBoard(Frame.downscale(p.pixels, p.width, p.height))!!
        assertFalse(board.isMyTurn)
        assertEquals(159f, board.top, 1.5f)
    }

    @Test
    fun anyTimeLeft() {
        for (time in listOf(1f, 0.97f, 0.5f, 0.1f)) for (isMine in listOf(true, false)) {
            val p = DominoPicture(listOf(3, 9), 0, emptyList(), 7, 12, isMyTurn = isMine, time = time).draw()
            assertEquals("$time", isMine, DominoDetector.findBoard(Frame.downscale(p.pixels, p.width, p.height))?.isMyTurn)
        }
    }

    /** A tile is moving: something is missing, or is where it cannot be. */
    @Test
    fun notWhole() {
        val layout = DominoLayout(Random(1)).apply { play(Domino.tile(2, 3), 0); play(Domino.tile(3, 3), 1) }
        fun sight(theirs: Int, more: List<DominoLayout.Placed> = emptyList()) =
            read(DominoPicture(listOf(Domino.tile(4, 4), Domino.tile(3, 6)), 1 shl Domino.tile(3, 6), layout.tiles + more, theirs, 14).draw())
        assertFalse(sight(9)!!.isWhole)
        assertNull(sight(8, listOf(DominoLayout.Placed(Domino.tile(3, 5), 2.6f, 0.3f, 2.08f, 1f, 3))))
        assertNull(sight(8, listOf(DominoLayout.Placed(Domino.tile(4, 5), 0f, 3f, 2.08f, 1f, 4))))
    }

    /** What is drawn over the game while the advice shows hides none of what tells that it is over. */
    @Test
    fun stillMyTurn() {
        fun picture(isMine: Boolean, time: Float) = DominoPicture(listOf(3, 9), 0, emptyList(), 7, 12, isMyTurn = isMine, time = time).draw().let { Frame.downscale(it.pixels, it.width, it.height) }
        val board = DominoDetector.findBoard(picture(true, 0.9f))!!
        assertTrue(DominoDetector.isStillMyTurn(picture(true, 0.9f), board))
        assertTrue(DominoDetector.isStillMyTurn(picture(true, 0.1f), board))
        assertFalse(DominoDetector.isStillMyTurn(picture(false, 1f), board))
        assertFalse(DominoDetector.isStillMyTurn(Frame(360, 820, IntArray(360 * 820) { 0x2b8bda }), board))
    }

    @Test
    fun sides() {
        val layout = DominoLayout(Random(1)).apply { play(Domino.tile(2, 3), 0); play(Domino.tile(3, 3), 1); play(Domino.tile(3, 6), 1) }
        val s = read(DominoPicture(listOf(Domino.tile(2, 6)), 1 shl Domino.tile(2, 6), layout.tiles, 7, 14).draw())!!
        val names = (0..1).associate { s.line.ends[it]!!.value to s.line.side(it, null) }
        assertEquals(mapOf(2 to DominoLine.Side.LEFT, 6 to DominoLine.Side.RIGHT), names)
        val spinner = Domino.tile(3, 3)
        val all = (0..3).map { s.line.side(it, spinner) }
        assertEquals(setOf(DominoLine.Side.LEFT, DominoLine.Side.RIGHT, DominoLine.Side.TOP, DominoLine.Side.BOTTOM), all.toSet())
    }
}
