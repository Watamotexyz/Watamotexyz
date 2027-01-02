package com.watamote.plato

import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Bay
import com.watamote.plato.core.BayDetector
import com.watamote.plato.core.BayPlace
import com.watamote.plato.core.BayShot
import com.watamote.plato.core.BaySight
import com.watamote.plato.core.BaySolver
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import com.watamote.plato.core.Pt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** "Bubble Bay". Both players shoot at the same time: the faster the better. */
class BayGame(host: Host) : Game(host) {
    override val kind = GameKind.BUBBLES
    override val hasTurns get() = false

    private val solver = BaySolver()
    private val places = Memo<BayPlace?>()
    private val sights = Memo<BaySight?>()
    private var place: BayPlace? = null
    /** What was read the last time, and since when it is like that. */
    private var seen: BaySight? = null
    private var since = 0L
    private var searchedAt = 0L

    /** What is on screen now. */
    private var shown: BaySight? = null
    private var shot: BayShot? = null
    private var missingSince = 0L

    override val pace = 30L

    override val area get() = place?.let { Area(it.left.toInt(), it.top.toInt(), it.right.toInt(), (it.top + TEXT * it.width).toInt()) }

    override fun placeForText(frame: Frame) = BayDetector.find(frame)?.let(::textY)

    /** On the grass under the game. */
    private fun textY(p: BayPlace) = p.top + TEXT * p.width

    private fun read(sight: Sight): BaySight? {
        val frame = sight.frame ?: return null
        place = places.of(frame) { BayDetector.find(frame) }
        val at = place ?: return null
        return sights.of(frame, at) { BayDetector.read(frame, at) }
    }

    override fun look(sight: Sight, asked: Boolean): Look {
        // The other games say in the header whose turn it is.
        if (sight.turn != null || place == null && !asked && sight.time - searchedAt < SEARCH_MS) return Look.ABSENT
        searchedAt = sight.time
        val now = read(sight)
        if (place == null) return Look.ABSENT
        if (now == null || !isSame(now, seen)) {
            seen = now
            since = sight.time
            return Look.MOVING
        }
        // What does not move any more is no bubble.
        if (now.isMoving && sight.time - since < FLIGHT_MS) return Look.MOVING
        return if (sight.time - since >= STILL_MS) Look.READY else Look.MOVING
    }

    /** The bubbles move a little all the time. */
    private fun isSame(a: BaySight, b: BaySight?) =
        b != null && a.color == b.color && a.next == b.next && a.shape == b.shape && a.cells == b.cells && abs(a.firstRow - b.firstRow) < 1.5f

    override fun think(asked: Boolean) {
        val now = seen ?: return host.rest()
        val best = solver.advise(now.shape, now.cells, now.from, now.color, now.next).firstOrNull() ?: return host.rest()
        Log.d(TAG, "bubbles: ${Bay.NAMES[now.color]} at ${Math.toDegrees(best.angle.toDouble()).toInt()} degrees, ${best.popped} + ${best.dropped}")
        host.present(this, needsTurn = false) { show(now, best) }
    }

    private fun show(now: BaySight, best: BayShot) {
        shown = now
        shot = best
        missingSince = 0
        val way = best.path.map { screen(now.onScreen(it)) }
        // As far as possible on the straight part: a finger is not exact.
        val far = hypot(way[1].x - way[0].x, way[1].y - way[0].y) * if (way.size > 2) 0.93f else 0.8f
        val aim = Pt(way[0].x + far * cos(best.angle), way[0].y - far * sin(best.angle))
        val popped = if (best.popped > 0) "Éclate ${best.popped} bulles" else "Pose-la ici"
        val why = when {
            best.dropped > 1 -> "et fait tomber ${best.dropped} autres"
            best.dropped == 1 -> "et en fait tomber une autre"
            best.popped > 0 -> "Vise le rond vert"
            else -> "pour préparer la suite"
        }
        val content = OverlayContent(
            title = popped, subtitle = why, textY = textY(now.place) * host.scale, good = best.popped > 0,
            bay = BayDrawing(way, android.graphics.PointF(aim.x, aim.y), now.pitch / 2 * host.scale, best.popped > 0),
            notes = if (host.debug) listOf(host.timing, "${now.count} bulles, ${Bay.NAMES[now.color]} puis ${Bay.NAMES[now.next]}") else emptyList()
        )
        host.ui { show(content) }
    }

    override fun follow(sight: Sight) {
        val then = shown ?: return host.reset()
        val best = shot ?: return host.reset()
        val now = read(sight)
        if (now == null) {
            // It was shot, or something hides the game.
            if (missingSince == 0L) missingSince = sight.time
            if (sight.time - missingSince >= GONE_MS) host.reset()
            return
        }
        missingSince = 0
        if (isSame(now, then) && (then.isMoving || !now.isMoving)) return
        // Another bubble to shoot, or other ones on the board: this stays when it still does the same.
        val isSameShot = now.color == then.color && now.next == then.next && now.shape == then.shape && abs(now.firstRow - then.firstRow) < 1.5f &&
            BaySolver.check(now.shape, now.cells, now.from, now.color, best)
        if (isSameShot) shown = now else host.reset()
    }

    private companion object {
        const val TAG = "PlatoHelper"
        const val SEARCH_MS = 200L
        /** What flies is somewhere else by then. */
        const val STILL_MS = 30L
        const val GONE_MS = 50L
        const val FLIGHT_MS = 700L
        /** Height of the text under the top of the game, in widths of it. */
        const val TEXT = 1.69f
    }
}
