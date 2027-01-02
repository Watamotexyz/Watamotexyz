package com.watamote.plato.core

import com.watamote.plato.core.DraughtsTracker.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DraughtsTrackerTest {
    private val tracker = DraughtsTracker()
    private var time = 1000L

    private fun sight(b: DraughtsBoard, me: Int, marks: List<Int> = emptyList()) =
        DraughtsSight(b.rules, IntArray(b.rules.squares) { b[it] * me }, emptySet(), marks)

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
            assertEquals(State.MOVING, t.see(sight(b, me), true, 300))
            assertEquals(State.MINE, t.see(sight(b, me), true, 600))
            assertEquals(b.copy(isMine = true), t.board)
        }
    }
}
