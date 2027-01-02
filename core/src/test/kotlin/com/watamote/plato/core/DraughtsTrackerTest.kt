package com.watamote.plato.core

import com.watamote.plato.core.DraughtsTracker.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DraughtsTrackerTest {
    private val tracker = DraughtsTracker()
    private var time = 1000L

    private fun sight(b: DraughtsBoard, me: Int, marks: List<Int> = emptyList(), unclear: Set<Int> = emptySet(), doubtful: Set<Int> = emptySet()) =
        DraughtsSight(b.rules, IntArray(b.rules.squares) { b[it] * me }, unclear, marks, doubtful)

    /** One look at the screen. */
    private fun look(s: DraughtsSight, isMyTurn: Boolean): State {
        time += 30
        return tracker.see(s, isMyTurn, time)
    }

    private val rules = DraughtsRules.ENGLISH
    /** Such as "c3". */
    private fun at(name: String) = rules.square(8 - (name[1] - '0'), name[0] - 'a')
    private fun squares(names: String) = names.split(' ').filter { it.isNotEmpty() }.map(::at)
    private fun bits(names: String) = squares(names).fold(0L) { all, s -> all or (1L shl s) }
    private fun board(mine: String, theirs: String, isMine: Boolean, myKings: String = "", theirKings: String = "") =
        DraughtsBoard(rules, bits(mine), bits(myKings), bits(theirs), bits(theirKings), isMine)
    private fun DraughtsBoard.play(move: String) = move.split('-').let { (a, b) -> after(moves().first { it.from == at(a) && it.to == at(b) }) }
    private fun ends(move: String) = move.split('-').map(::at)

    /** Shows this for a while; the last answer. */
    private fun show(s: DraughtsSight, isMyTurn: Boolean, millis: Int = 120): State {
        var state = tracker.see(s, isMyTurn, time)
        for (t in 0 until millis step 40) {
            time += 40
            state = tracker.see(s, isMyTurn, time)
        }
        return state
    }

    /** The board after some jumps of a move. */
    private fun halfway(b: DraughtsBoard, m: DraughtsMove, jumps: Int, areGone: Boolean): DraughtsBoard {
        val from = 1L shl m.from
        val to = 1L shl m.path[jumps - 1]
        var gone = 0L
        for (s in 0 until b.rules.squares) if (areGone && m.taken ushr s and 1L != 0L && jumps == m.path.size - 1 && gone == 0L) gone = 1L shl s
        return b.copy(
            myMen = if (b.myMen and from != 0L) b.myMen xor from or to else b.myMen, myKings = if (b.myKings and from != 0L) b.myKings xor from or to else b.myKings,
            theirMen = b.theirMen and gone.inv(), theirKings = b.theirKings and gone.inv()
        )
    }

    @Test
    fun followsWholeGames() {
        val random = Random(6)
        var long = 0
        for (rules in DraughtsRules.values()) for (me in listOf(1, -1)) repeat(12) {
            var b = DraughtsBoard.start(rules, random.nextBoolean())
            time += 10_000
            assertEquals(if (b.isMine) State.MINE else State.THEIRS, show(sight(b, me), b.isMine))
            for (ply in 0 until 80) {
                val moves = b.moves()
                if (moves.isEmpty()) break
                val m = moves.random(random)
                if (b.isMine && m.path.size > 1) {
                    long++
                    val jumps = 1 + random.nextInt(m.path.size - 1)
                    val half = halfway(b, m, jumps, random.nextBoolean())
                    assertEquals(State.MINE, show(sight(half, me), true))
                    assertEquals(b, tracker.board)
                    assertEquals(jumps, tracker.done)
                    assertTrue(tracker.going.any { it.from == m.from && it.to == m.to && it.taken == m.taken })
                }
                b = b.after(m)
                if (b.theirs == 0L || b.mine == 0L) break
                // The turn changes a bit later than the pieces.
                if (random.nextBoolean()) show(sight(b, me), !b.isMine)
                assertEquals(if (b.isMine) State.MINE else State.THEIRS, show(sight(b, me), b.isMine))
                assertEquals(b, tracker.board)
                assertEquals(me, tracker.mine)
            }
        }
        assertTrue("$long", long > 20)
    }

    @Test
    fun joinsAGameThatIsGoingOn() {
        val random = Random(1)
        for (rules in DraughtsRules.values()) for (me in listOf(1, -1)) {
            var b = DraughtsBoard.start(rules, true)
            repeat(21) { b = b.after(b.moves().random(random)) }
            time += 10_000
            val t = DraughtsTracker()
            t.see(sight(b, me), true, 0)
            assertEquals(State.MOVING, t.see(sight(b, me), true, 200))
            assertEquals(State.MINE, t.see(sight(b, me), true, 600))
            assertEquals(b.copy(isMine = true), t.board)
        }
    }

    @Test
    fun theEdgesOfTheSquaresTellAtOnce() {
        for (me in listOf(1, -1)) {
            time += 10_000
            var b = DraughtsBoard.start(rules, true)
            show(sight(b, me), true)
            for ((mine, theirs) in listOf("c3-d4" to "b6-c5", "d4-b6" to "a7-c5")) {
                b = b.play(mine)
                assertEquals(State.THEIRS, look(sight(b, me, ends(mine)), false))
                assertEquals(b, tracker.board)
                // The piece has left, and it is over nothing that could be read.
                val after = b.play(theirs)
                val way = sight(b, me, ends(theirs)).also { it.squares[ends(theirs)[0]] = 0 }
                assertEquals(State.MINE, look(DraughtsSight(rules, way.squares, emptySet(), ends(theirs)), true))
                assertEquals(after, tracker.board)
                b = after
                // And once it is there, nothing changes any more.
                val version = tracker.version
                assertEquals(State.MINE, show(sight(b, me, ends(theirs)), true, 600))
                assertEquals(version, tracker.version)
            }
        }
    }

    /** Somebody who answers before we looked: my move and theirs at once, whatever the header says. */
    @Test
    fun answersAtOnce() {
        val random = Random(9)
        for (rules in DraughtsRules.values()) for (me in listOf(1, -1)) repeat(8) {
            time += 10_000
            var b = DraughtsBoard.start(rules, true)
            assertEquals(State.MINE, show(sight(b, me), true))
            while (true) {
                val mine = b.moves().randomOrNull(random) ?: break
                val between = b.after(mine)
                val theirs = between.moves().randomOrNull(random) ?: break
                b = between.after(theirs)
                if (b.mine == 0L || b.moves().isEmpty()) break
                val header = random.nextBoolean()
                val marks = if (theirs.from == theirs.to) emptyList() else listOf(theirs.from, theirs.to)
                assertEquals(State.MINE, show(sight(b, me, marks), header, 280))
                assertEquals(b, tracker.board)
            }
        }
    }

    /** A man with something that looks like a crown is still a man, and so is one that we never saw become a king. */
    @Test
    fun onlyMovesMakeKings() {
        var b = board("a3 c3 e3 b2", "h8 f8 d8 b6", true)
        show(sight(b, 1), true, 600)
        assertEquals(b, tracker.board)
        // For a moment, something shines on c3.
        val shining = sight(b, 1).also { it.squares[at("c3")] = 2 }
        assertEquals(State.MINE, show(DraughtsSight(rules, shining.squares, emptySet(), emptyList()), true, 200))
        assertEquals(b, tracker.board)
        // A man that arrives is a king, even if that cannot be read.
        b = board("a7 c3", "h8 h6", true)
        show(sight(b, 1), true, 600)
        b = b.play("a7-b8")
        assertEquals(2, b[at("b8")])
        val plain = sight(b, 1, ends("a7-b8"), doubtful = setOf(at("b8"))).also { it.squares[at("b8")] = 1 }
        assertEquals(State.THEIRS, look(DraughtsSight(rules, plain.squares, emptySet(), ends("a7-b8"), setOf(at("b8"))), false))
        assertEquals(b, tracker.board)
    }

    /** We came too late to know a king, and it can be seen better now. */
    @Test
    fun correctsAKing() {
        val b = board("a3 c3", "h8", true, theirKings = "b2")
        val unsure = sight(b, 1, doubtful = setOf(at("b2"))).squares.copyOf().also { it[at("b2")] = -1 }
        show(DraughtsSight(rules, unsure, emptySet(), emptyList(), setOf(at("b2"))), true, 600)
        assertEquals(-1, tracker.board!![at("b2")])
        val version = tracker.version
        show(sight(b, 1), true, 600)
        assertEquals(b, tracker.board)
        assertTrue(tracker.version > version)
    }

    @Test
    fun aPieceInMyHand() {
        val b = board("a3 c3 e3", "h8 f8 d8", true)
        show(sight(b, 1), true, 600)
        val version = tracker.version
        val held = sight(b, 1).squares.copyOf().also { it[at("c3")] = 0 }
        assertEquals(State.MOVING, show(DraughtsSight(rules, held, emptySet(), emptyList()), true, 2000))
        assertEquals(version, tracker.version)
        // Over b4 it seems to be there, and then it comes back to c3.
        val over = held.copyOf().also { it[at("b4")] = 1 }
        show(DraughtsSight(rules, over, emptySet(), emptyList()), true, 200)
        assertEquals(State.MINE, show(sight(b, 1), true, 200))
        assertEquals(b, tracker.board)
        // At last it goes to d4.
        val after = b.play("c3-d4")
        show(DraughtsSight(rules, held, emptySet(), emptyList()), true, 200)
        assertEquals(State.THEIRS, show(sight(after, 1, ends("c3-d4")), false))
        assertEquals(after, tracker.board)
    }

    /** What cannot be read does not stop the help. */
    @Test
    fun somethingThatCannotBeRead() {
        val b = board("a3 c3 e3", "h8 f8 d8", false)
        show(sight(b, 1), false, 600)
        val after = b.play("h8-g7")
        assertEquals(State.MINE, show(sight(after, 1, ends("h8-g7"), setOf(at("c3"), at("d4"))), true, 300))
        assertEquals(after, tracker.board)
        // The same when it was there from the start.
        val t = DraughtsTracker()
        var state = State.MOVING
        for (ms in 0L..900L step 30) state = t.see(sight(after, 1, ends("h8-g7"), setOf(at("d4"))), true, 50_000 + ms)
        assertEquals(State.MINE, state)
        assertEquals(after, t.board)
    }

    /** They take two pieces, one after the other: nothing can be played before the end. */
    @Test
    fun theyTakeTwo() {
        val b = board("b4 b2 h2", "a5 h8", false).let { it.copy(myMen = bits("b4 d2 h2")) }
        val m = b.moves().single { it.path.size == 2 }
        show(sight(b, 1), false, 600)
        val half = b.copy(theirMen = b.theirMen xor (1L shl m.from) xor (1L shl m.path[0]), myMen = b.myMen and bits("b4").inv())
        assertEquals(State.MOVING, show(sight(half, 1, listOf(m.from, m.path[0])), false, 900))
        assertEquals(State.MOVING, show(sight(half, 1, listOf(m.from, m.path[0])), true, 300))
        val after = b.after(m)
        show(sight(after, 1, listOf(m.from, m.to)), true)
        assertEquals(after, tracker.board)
    }
}
