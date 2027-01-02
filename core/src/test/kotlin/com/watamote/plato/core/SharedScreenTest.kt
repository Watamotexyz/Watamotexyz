package com.watamote.plato.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** The games of another phone, seen through a call: see [SharedScreen]. */
class SharedScreenTest {
    private fun small(f: Frame) = Frame.downscale(f.pixels, f.width, f.height)

    /** What the app looks at. */
    private fun Frame.part(area: Area): Frame = Reduction(width, height).onScreen(area).let { a ->
        Frame(a.width, a.height, IntArray(a.width * a.height) { pixels[(a.top + it / a.width) * width + a.left + it % a.width] })
    }

    /** The other phone can have a higher bar at the top of the screen. */
    private fun downs(rounds: Int) = List(rounds) { listOf(40, 0, 70, 26)[it % 4] }

    @Test
    fun chess() {
        val random = Random(5)
        for ((round, down) in downs(12).withIndex()) {
            val board = ChessBoard.start()
            var last = 0
            repeat(listOf(0, 9, 31, 60)[round % 4]) {
                val moves = board.legalMoves()
                if (moves.isNotEmpty()) last = moves[random.nextInt(moves.size)].also { board.play(it) }
            }
            val me = if (round % 2 == 0) Chess.WHITE else Chess.BLACK
            val sharp = SharedScreen.of(ChessPicture(board, me, ChessPicture.WOOD, lastMove = last).draw(), down)
            val frame = small(sharp)
            val what = "round $round: $board"
            val found = ChessDetector.find(frame)
            assertNotNull(what, found)
            val turn = SceneDetector.detectTurn(frame)
            assertNotNull(what, turn)
            val lower = ChessDetector.lowerHeader(turn!!)
            assertEquals(what, me, ChessDetector.mySide(sharp, sharp.width, true, lower))
            assertEquals(what, 296, ChessDetector.clock(sharp, sharp.width, true, lower))
            assertTrue(what, ChessDetector.isMyTurn(frame, found!!) && ChessDetector.isLive(frame, found))
            val sight = ChessDetector.read(sharp, ChessDetector.adjust(sharp, found.scaled(2f)), me)!!
            val wrong = (0 until 64).filter { sight.squares[it] != board[it] && it !in sight.unclear }.map { "${Chess.name(it)} ${board[it]} read as ${sight.squares[it]}" }
            assertTrue("$what: $wrong", wrong.isEmpty())
            assertTrue("$what: ${sight.unclear.map(Chess::name)}", sight.unclear.size <= 2)
        }
    }

    @Test
    fun draughts() {
        val random = Random(6)
        for ((round, down) in downs(12).withIndex()) {
            val rules = DraughtsRules.values()[round % DraughtsRules.values().size]
            var board = DraughtsBoard.start(rules, true)
            repeat(round * 7) { board.moves().randomOrNull(random)?.let { board = board.after(it) } }
            val me = if (round % 2 == 0) 1 else -1
            val frame = small(SharedScreen.of(DraughtsPicture(board, me).draw(), down))
            val what = "round $round, me $me\n$board"
            val g = DraughtsDetector.find(frame)
            assertNotNull(what, g)
            val s = DraughtsDetector.read(frame, g!!)!!
            assertTrue("$what: unclear ${s.unclear}", s.unclear.isEmpty())
            for (i in s.squares.indices) assertEquals("$what: square $i", board[i] * me, s.squares[i])
        }
    }

    @Test
    fun dominoes() {
        for ((round, down) in downs(12).withIndex()) {
            val random = Random(round)
            val tiles = (0 until Domino.TILES).shuffled(random)
            val game = DominoRound(round % 3 == 2, 100)
            for (i in 0 until 14) game.hands[i / 7] = game.hands[i / 7] or (1 shl tiles[i])
            for (i in 14 until 28) game.stock[game.stockEnd++] = tiles[i]
            val layout = DominoLayout(random)
            val moves = IntArray(200)
            repeat(round) {
                val n = game.moves(moves)
                if (game.isOver || n == 0) return@repeat
                moves[random.nextInt(n)].let { layout.play(it shr 2, it and 3); game.play(it) }
            }
            if (game.isOver || layout.isMessy || game.hands[0] == 0) continue
            val hand = Domino.tiles(game.hands[0]).shuffled(random)
            val bright = game.hands[0] and game.chain.playable(round % 3 == 2)
            val boneyard = game.stockEnd - game.stockAt
            val sharp = SharedScreen.of(DominoPicture(hand, bright, layout.tiles, Integer.bitCount(game.hands[1]), boneyard, listOf(15, 30, 100)).draw(), down)
            val what = "round $round"
            val board = DominoDetector.findBoard(small(sharp))
            assertNotNull(what, board)
            val s = DominoDetector.read(sharp, board!!.scaled(2f))
            assertNotNull(what, s)
            assertEquals(what, hand, s!!.hand.map { it.number })
            assertEquals(what, bright, s.bright)
            assertEquals(what, game.played, s.line.mask)
            assertEquals(what, boneyard, s.boneyard)
            assertEquals(what, listOf(15, 30, 100), s.scores)
        }
    }

    @Test
    fun ocho() {
        // Those that have no symbol in the corner are only known from real screenshots.
        val cards = OchoSymbols.ALL.map { it.first }.toSet().let { known -> (0 until Ocho.CARDS).filter { Ocho.kindOf(it) in known } }
        for ((round, down) in downs(16).withIndex()) {
            val random = Random(round)
            val hand = List(1 + round % 9) { cards.random(random) }
            val lit = hand.indices.filter { random.nextInt(3) == 0 }.toSet()
            val others = List(1 + round % 3) { random.nextInt(1, 22) }
            val top = cards.random(random)
            val sharp = SharedScreen.of(OchoPicture(top, hand, lit, others, round % 2 == 0).draw(), down)
            val what = "round $round: ${Ocho.name(top)}, ${hand.map(Ocho::name)}"
            val table = OchoDetector.find(small(sharp))
            assertNotNull(what, table)
            assertTrue(what, table!!.isMyTurn)
            val s = OchoDetector.read(sharp, table.scaled(2f))
            assertNotNull(what, s)
            assertEquals(what, Ocho.name(top), Ocho.name(s!!.top.card))
            assertEquals(what, hand.map(Ocho::name), s.hand.map { Ocho.name(it.card) })
            assertEquals(what, lit.toList(), s.hand.indices.filter { s.hand[it].isLit })
            assertEquals(what, others, s.others.map { it.cards })
        }
    }

    @Test
    fun bankroll() {
        val forSale = Bankroll.squares.indices.filter { Bankroll.squares[it].isForSale }
        for ((round, down) in downs(12).withIndex()) {
            val random = Random(round)
            val owner = IntArray(Bankroll.count) { if (it in forSale) listOf(-1, -1, 0, 1).random(random) else -1 }
            val rents = IntArray(Bankroll.count) { listOf(10, 15, 25, 30, 47, 60, 80, 90, 135, 250, 380).random(random) }
            val cash = IntArray(2) { random.nextInt(0, 1500) }
            val worth = IntArray(2) { random.nextInt(5, 2990) }
            val at = IntArray(2) { random.nextInt(Bankroll.count) }
            val sharp = SharedScreen.of(BankrollPicture(cash, worth, at, owner, rents, 5 + round).draw(), down)
            val frame = small(sharp)
            val what = "round $round"
            val grid = BankrollDetector.findGrid(frame)
            assertNotNull(what, grid)
            val s = BankrollDetector.read(sharp, grid!!.scaled(2f), BankrollDetector.findButtons(frame, grid).scaled(2f))
            assertNotNull(what, s)
            assertEquals(what, cash.toList(), s!!.cash.toList())
            assertEquals(what, worth.toList(), s.worth.toList())
            assertEquals(what, at.toList(), s.at.toList())
            assertEquals(what, 5 + round to 3000, s.turnsLeft to s.goal)
            for (i in forSale) if (s.owner[i] != BankrollSight.HIDDEN) {
                assertEquals("$what: ${Bankroll.squares[i].name}", owner[i], s.owner[i])
                // One that cannot be read is worked out.
                if (owner[i] >= 0) assertTrue("$what: ${Bankroll.squares[i].name}, ${rents[i]} read as ${s.shown[i]}", s.shown[i] == rents[i] || s.shown[i] == 0)
            }
        }
    }

    @Test
    fun spelldown() {
        fun row(guess: String, secret: String) = SpellRow(guess, SpellRules.colors(SpellWords.pack(guess)!!, SpellWords.pack(secret)!!))
        val grids = listOf(
            listOf(row("POULE", "LOGER"), row("JOKER", "LOGER"), row("LOGER", "LOGER")), listOf(row("WHISK", "QUICK")), emptyList(),
            listOf("AVOIR", "BEFFE", "GYMNA", "DUVET", "ZZXQX", "MAGOT").map { row(it, "MAGIE") }
        )
        for (down in downs(4)) for (selected in listOf(-1, 2)) {
            val sharp = SharedScreen.of(SpellPicture(720).grids(grids, selected).scores(125, 90).frame(), down)
            val frame = small(sharp)
            val layout = SpellDetector.find(frame)
            assertNotNull("$down", layout)
            assertEquals("$down", selected, SpellDetector.selected(frame, layout!!))
            val read = SpellDetector.read(sharp, layout.scaled(2f))
            assertEquals("$down", grids, read.map { it.rows })
            assertEquals("$down", 125 to 90, SpellDetector.scores(sharp, layout.scaled(2f)))
        }
    }

    @Test
    fun pool() {
        val random = java.util.Random(3)
        var wrong = 0
        var all = 0
        for ((round, down) in downs(8).withIndex()) {
            val balls = PoolBalls().apply {
                for (b in (1..15).shuffled(random).take(listOf(15, 9, 4)[round % 3]) + 0) while (b !in this) {
                    val x = 14 + random.nextFloat() * 415
                    val y = 14 + random.nextFloat() * 856
                    if (isFree(x, y, margin = 0.3f)) put(b, x, y)
                }
            }
            val picture = PoolPicture(720, 1640, random = random).table(power = if (round % 2 == 0) 0f else 0.5f).balls(balls)
            val sharp = SharedScreen.of(Frame(720, 1640, picture.pixels()), down)
            val frame = small(sharp)
            val what = "round $round"
            val found = PoolDetector.find(frame)
            assertNotNull(what, found)
            val area = found!!.area(frame.width, frame.height)
            val s = PoolDetector.read(sharp.part(area), found.inside(area, 2f)) ?: throw AssertionError(what)
            for (b in 0..15) if (b in balls) {
                all++
                fun away(seen: Int) = hypot(s.balls.x[seen] - balls.x[b], s.balls.y[seen] - balls.y[b])
                val near = (0..15).filter { it in s.balls }.minByOrNull(::away)
                if (near != b || away(b) > 1.5f) wrong++.also { println("$what: $b read as $near") }
            }
        }
        println("$wrong of $all balls misread")
        assertTrue(wrong <= all / 20)
    }

    @Test
    fun bubbleBay() {
        val random = Random(4)
        val shape = BayShape(Bay.USUAL_COLUMNS, 11, true)
        for ((round, down) in downs(12).withIndex()) {
            val field = BayField(shape, ByteArray(shape.cells))
            for (r in 0 until round % 9) for (c in 0 until shape.count(r)) {
                val i = shape.cell(r, c)
                if ((r == 0 || shape.around[i].any { it < i && field.cells[it] > 0 }) && random.nextDouble() < 0.7) field.cells[i] = (1 + random.nextInt(8)).toByte()
            }
            val cells = field.cells.map { it.toInt() }
            val frame = small(SharedScreen.of(BayPicture(shape, cells, 1 + round % 8, 1 + (round + 3) % 8, seed = round).draw(), down))
            val what = "round $round"
            val place = BayDetector.find(frame)
            assertNotNull(what, place)
            val s = BayDetector.read(frame, place!!)
            assertNotNull(what, s)
            assertEquals(what, 1 + round % 8 to 1 + (round + 3) % 8, s!!.color to s.next)
            assertEquals(what, cells.count { it != Bay.NONE }, s.count)
            if (s.count > 0) for (i in cells.indices) if (cells[i] != Bay.NONE) assertEquals("$what: $i", cells[i], s.cells[i])
        }
    }

    @Test
    fun bowling() {
        val random = Random(6)
        for ((round, down) in downs(12).withIndex()) {
            val standing = if (round == 0) Bowling.SPOTS.indices.toList() else Bowling.SPOTS.indices.filter { random.nextInt(10) < 1 + round % 8 }
            val sharp = SharedScreen.of(BowlingPicture(standing.associateWith { Bowling.SPOTS[it] }, color = listOf(0x0a5cf3, 0xe10604, 0x12a53c, 0x8a1ae0)[round % 4]).draw(), down)
            val what = "round $round, pins ${Bowling.names(standing)}"
            val s = BowlingDetector.find(small(sharp))
            assertNotNull(what, s)
            val area = BowlingDetector.pinArea(s!!.lane, Frame.WORK_WIDTH)
            assertEquals(what, standing, BowlingDetector.pins(sharp.part(area), s.lane.from(area.left, area.top).scaled(2f)).keys.sorted())
            assertTrue("$what: ${s.from}", abs(s.from.x - Bowling.START.x) < 0.02f)
        }
    }
}
