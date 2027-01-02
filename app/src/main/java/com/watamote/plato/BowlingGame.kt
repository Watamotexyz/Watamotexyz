package com.watamote.plato

import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Bowling
import com.watamote.plato.core.BowlingDetector
import com.watamote.plato.core.BowlingMemory
import com.watamote.plato.core.BowlingSight
import com.watamote.plato.core.BowlingSolver
import com.watamote.plato.core.BowlingThrow
import com.watamote.plato.core.BowlingWay
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import com.watamote.plato.core.Pt

/** "Bowling": shows the line to slide along, then watches where the ball really goes. */
class BowlingGame(host: Host) : Game(host) {
    override val kind = GameKind.BOWLING

    private val sights = Memo<BowlingSight?>()
    private val rolls = Memo<Float?>()
    private val memory = BowlingMemory()
    private val way = BowlingWay()

    private var seen: BowlingSight? = null
    private var pins: Map<Int, Pt> = emptyMap()
    private var since = 0L
    private var searchedAt = 0L

    /** Where the line on screen leads to, in widths of the lane. */
    private var aimed = 0f
    private var rollingSince = 0L

    override val pace = 30L

    override val area get() = seen?.let { BowlingDetector.pinArea(it.lane, Frame.WORK_WIDTH) }

    override fun placeForText(frame: Frame) = BowlingDetector.find(frame)?.let(::textY)

    /** Under the ball. */
    private fun textY(s: BowlingSight) = s.ball.y + 2.05f * s.radius

    override fun look(sight: Sight, asked: Boolean): Look {
        if (sight.turn == null && !asked || seen == null && !asked && sight.time - searchedAt < SEARCH_MS) return leave()
        searchedAt = sight.time
        val frame = sight.frame ?: return leave()
        val now = sights.of(frame) { BowlingDetector.find(frame) } ?: return leave()
        val standing = standing(now) ?: return leave()
        seen = now
        if (standing != pins || standing.isEmpty()) {
            pins = standing
            since = sight.time
            return Look.MOVING
        }
        return if (sight.time - since >= STILL_MS) Look.READY else Look.MOVING
    }

    private fun standing(s: BowlingSight): Map<Int, Pt>? {
        val place = BowlingDetector.pinArea(s.lane, Frame.WORK_WIDTH)
        return host.grabSharp(place)?.let { BowlingDetector.pins(it, s.lane.from(place.left, place.top).scaled(host.scale)) }
    }

    private fun leave(): Look {
        seen = null
        pins = emptyMap()
        return Look.ABSENT
    }

    override fun warmUp() {
        BowlingSolver.advise(Bowling.SPOTS.withIndex().associate { it.index to it.value }, Bowling.START, isLast = false)
    }

    override fun think(asked: Boolean) {
        val now = seen ?: return host.rest()
        val standing = pins
        val best = BowlingSolver.advise(standing, now.from, isLast = standing.size < Bowling.PINS) ?: return host.rest()
        host.present(this, needsTurn = !asked) {
            // The pins may be others by now.
            if (standing(now) == standing) show(now, standing, best) else host.reset()
        }
    }

    private fun show(now: BowlingSight, standing: Map<Int, Pt>, best: BowlingThrow) {
        aimed = memory.aim(best.at)
        rollingSince = 0
        way.clear()
        Log.d(TAG, "bowling: ${Bowling.names(standing.keys)} stand, to ${best.at} by aiming at $aimed, ${best.fallen} fall, all ${best.all}")
        // The middle of the ball is over the place where it touches the floor.
        val floor = now.lane.onScreen(Pt(aimed, Bowling.LENGTH))
        val radius = Bowling.BALL * now.lane.width(floor.y)
        val to = Pt(floor.x, floor.y - 0.9f * radius)
        val count = standing.size
        val content = OverlayContent(
            title = when {
                count == Bowling.PINS -> "Vise le strike"
                best.all >= 0.5f -> "Vise le spare"
                best.all >= 0.1f -> "Tente le spare"
                else -> "Fais-en tomber ${Math.round(best.fallen)}"
            },
            subtitle = where(standing, best) + "\nAppuie sur la boule, puis glisse sur la ligne",
            textY = textY(now) * host.scale, good = count == Bowling.PINS || best.all >= 0.5f,
            lane = LaneDrawing(screen(now.ball), now.radius * host.scale, screen(to), radius * host.scale),
            notes = if (host.debug) listOf(host.timing, "Debout : ${Bowling.names(standing.keys)}") else emptyList()
        )
        host.ui { show(content) }
    }

    private fun where(standing: Map<Int, Pt>, best: BowlingThrow): String {
        val first = standing[best.first] ?: return "Entre les quilles"
        val name = when {
            standing.size == 1 -> "la quille"
            best.first == 0 -> "la quille de devant"
            else -> "la quille ${best.first + 1}"
        }
        val side = best.at - first.x
        return if (side < -SIDE) "Juste à gauche de $name" else if (side > SIDE) "Juste à droite de $name" else "En plein sur $name"
    }

    override fun follow(sight: Sight) {
        val now = seen ?: return host.reset()
        val frame = sight.frame ?: return
        val isWaiting = BowlingDetector.isWaiting(frame)
        if (rollingSince == 0L) {
            if (sight.turn == null) return host.reset()
            if (isWaiting) return
            // The camera goes with the ball: nothing on the screen is where it was.
            rollingSince = sight.time
            host.ui { show(OverlayContent()) }
        }
        val time = sight.time - rollingSince
        if (isWaiting && time > SHORTEST_ROLL_MS || sight.turn == null || time > LONGEST_ROLL_MS) {
            way.end()?.let {
                Log.d(TAG, "bowling: aimed at $aimed, went to $it")
                memory.add(aimed, it)
            }
            return host.reset()
        }
        rolls.of(frame, now.color) { BowlingDetector.roll(frame, now.color) }?.let { way.add(sight.time, it) }
    }

    private companion object {
        const val TAG = "PlatoHelper"
        const val SEARCH_MS = 150L
        /** Pins that were just put down may still move. */
        const val STILL_MS = 120L
        const val SHORTEST_ROLL_MS = 600L
        const val LONGEST_ROLL_MS = 6000L
        /** Further than that from the middle of a pin is next to it. */
        const val SIDE = 0.015f
    }
}
