package com.watamote.plato

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import com.watamote.plato.core.AimReader
import com.watamote.plato.core.BoardCover
import com.watamote.plato.core.SpellWords
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What the full-screen layer draws. All coordinates are screen pixels. */
class OverlayContent(
    val title: String? = null,
    /** One line or several. */
    val subtitle: String? = null,
    /** Middle of the text panel. */
    val textY: Float = 0f,
    /** Turns the title green. */
    val good: Boolean = false,
    /** Chess pieces to show on both sides of the text, 0 for none: see [PieceIcon]. */
    val pieces: Pair<Int, Int> = 0 to 0,
    /** Dims the screen while the user is asked to point at something. */
    val prompt: String? = null,
    val golf: GolfDrawing? = null,
    val four: FourDrawing? = null,
    val box: BoxDrawing? = null,
    val bank: BankDrawing? = null,
    val word: WordDrawing? = null,
    val pick: PickDrawing? = null,
    val pool: PoolDrawing? = null,
    val spell: SpellDrawing? = null,
    val bay: BayDrawing? = null,
    val lane: LaneDrawing? = null,
    val debug: Bitmap? = null,
    val debugScale: Float = 1f,
    /** Small lines at the bottom, to check what was measured. */
    val notes: List<String> = emptyList()
)

class GolfDrawing(
    val ballRadius: Float,
    /** The player is pulling back: the game writes the strength next to the ball. */
    val aiming: Boolean,
    /** Where the tip of the game's white arrow must be: right direction and right strength. */
    val target: PointF,
    /** From the ball to the tip of the arrow at full strength. */
    val longest: Float,
    val aligned: Boolean,
    val shot: List<PointF>,
    /** The ball stops at the end of [shot] instead of reaching a hole or a portal. */
    val stops: Boolean,
    /** Shot expected after this one. */
    val next: List<PointF>
)

class FourDrawing(
    val landing: PointF,
    val cellRadius: Float,
    val gridTop: Float,
    /** Middle of the columns that let the opponent win. */
    val avoid: List<Float>,
    /** Pieces as they were recognized, to check them. */
    val mine: List<PointF> = emptyList(),
    val theirs: List<PointF> = emptyList()
)

/** The line to draw between two dots. */
class BoxDrawing(
    val from: PointF,
    val to: PointF,
    /** Distance between two dots. */
    val pitch: Float,
    /** Lines as they were recognized, to check them. */
    val known: List<Pair<PointF, PointF>> = emptyList()
)

/** Bankroll. */
class BankDrawing(
    /** The one to press. */
    val button: RectF?,
    /** The one to touch before that. */
    val square: RectF?,
    /** What each number of the die brings. */
    val landings: List<Landing>,
    /** The free place to write that. */
    val middle: RectF
) {
    enum class Mood { GOOD, CALM, BAD }

    /** @param at the edge of the square where it leads */
    class Landing(val at: PointF, val die: Int, val name: String, val text: String, val mood: Mood)
}

/** A word to draw with the finger: the middle of its tiles, in order. */
class WordDrawing(val path: List<PointF>, val radius: Float)

/**
 * A word to write.
 * @param grid the one to touch first, or null when that is done
 * @param keys those to press, in order: the same one can be there several times
 * @param first which letter of the word the first key writes, from 1
 */
class SpellDrawing(val grid: RectF?, val keys: List<RectF>, val first: Int)

/** A card, a tile or a piece to take, and where to put it. */
class PickDrawing(
    val from: RectF,
    /** Null when touching it is enough. */
    val to: RectF? = null,
    /** Radius of the corners. */
    val corner: Float,
    /** Where it has to go on the way. */
    val stops: List<RectF> = emptyList(),
    /** What was recognized, to check it. */
    val known: List<Known> = emptyList(),
    /** Both are squares of the same board: there is no room around them, and the arrow can go anywhere. */
    val onBoard: Boolean = false
) {
    class Known(val area: RectF, val name: String)
}

/** A shot of billiards. */
class PoolDrawing(
    /** Of a ball. */
    val radius: Float,
    val cue: PointF,
    /** Where the cue ball has to be put before that. */
    val place: PointF?,
    /** Where the cue ball turns, up to where it touches the first ball. */
    val aimed: List<PointF>,
    /** Its way from there. */
    val after: List<PointF>,
    /** The way of the ball that goes into the [pocket]. */
    val route: List<PointF>,
    val pocket: PointF?,
    /** The place on the power bar where the end of the stick has to be. */
    val power: PointF?,
    val good: Boolean,
    /** Balls as they were recognized, to check them. */
    val known: List<Pair<PointF, String>>
)

/** A bubble to shoot: its way, and where it ends. */
class BayDrawing(
    val way: List<PointF>,
    /** Far on the straight part, to aim at it. */
    val aim: PointF,
    val radius: Float,
    val good: Boolean
)

/** Where to slide the ball, and how big it is at both ends. */
class LaneDrawing(val from: PointF, val radius: Float, val to: PointF, val endRadius: Float)

class OverlayView(context: Context) : View(context) {

    var content = OverlayContent()
        set(value) {
            field = value
            invalidate()
        }

    private val location = IntArray(2)

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = width
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun sp(size: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)

    private fun text(size: Float) = fill(Color.WHITE).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(size)
    }

    private val dark = Color.rgb(30, 30, 30)
    private val green = Color.rgb(50, 255, 80)
    private val pathShadow = stroke(dark, 11f)
    private val path = stroke(AimReader.GUIDE_COLOR, 7f)
    private val railShadow = stroke(dark, 6f)
    private val rail = stroke(AimReader.GUIDE_COLOR, 3.5f)
    private val dashes = DashPathEffect(floatArrayOf(18f, 18f), 0f)
    private val nextShadow = stroke(dark, 7f).apply { pathEffect = dashes; strokeCap = Paint.Cap.BUTT }
    private val next = stroke(AimReader.GUIDE_COLOR, 4f).apply { pathEffect = dashes; strokeCap = Paint.Cap.BUTT }
    private val rebound = fill(Color.rgb(255, 140, 0))
    private val ballRing = stroke(green, 5f)
    private val targetShadow = stroke(dark, 11f)
    private val target = stroke(Color.rgb(255, 0, 160), 6f)
    private val targetGood = stroke(Color.rgb(0, 210, 70), 6f)
    private val cross = stroke(Color.rgb(255, 70, 70), 9f)
    private val pick = fill(green)
    private val linkShadow = stroke(dark, 1f)
    private val link = stroke(Color.rgb(0, 190, 70), 1f)
    private val wordLink = stroke(Color.rgb(25, 95, 255), 1f)
    private val wordArrow = fill(Color.rgb(25, 95, 255))
    private val panel = fill(Color.argb(195, 0, 0, 0))
    private val title = text(20f).apply { isFakeBoldText = true }
    private val subtitle = text(13f).apply { color = Color.rgb(225, 225, 225) }
    private val label = text(13f).apply { isFakeBoldText = true }
    private val cell = text(13f).apply { textAlign = Paint.Align.LEFT }
    private val pieceIcon = PieceIcon()

    override fun onDraw(canvas: Canvas) {
        // The window may start below the status bar: everything is given in screen coordinates.
        getLocationOnScreen(location)
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())
        val c = content
        val centerX = location[0] + width / 2f

        c.prompt?.let {
            canvas.drawColor(Color.argb(110, 0, 0, 0))
            drawText(canvas, centerX, location[1] + height * 0.2f, it, null, false)
            return
        }
        c.debug?.let {
            canvas.drawBitmap(it, null, RectF(0f, 0f, it.width * c.debugScale, it.height * c.debugScale), null)
        }
        c.golf?.let { drawGolf(canvas, it) }
        c.four?.let { drawFour(canvas, it) }
        c.box?.let { drawBox(canvas, it) }
        c.bank?.let { drawBank(canvas, it) }
        c.word?.let { drawWord(canvas, it) }
        c.pick?.let { drawPick(canvas, it) }
        c.pool?.let { drawPool(canvas, it) }
        c.spell?.let { drawSpell(canvas, it) }
        c.bay?.let { drawBay(canvas, it) }
        c.lane?.let { drawLane(canvas, it) }
        for ((i, note) in c.notes.asReversed().withIndex()) {
            drawNote(canvas, centerX, location[1] + height - sp(70f + 15f * i), note)
        }
        c.title?.let { drawText(canvas, centerX, c.textY, it, c.subtitle, c.good, c.pieces) }
    }

    private fun drawGolf(canvas: Canvas, g: GolfDrawing) {
        if (g.next.size > 1) {
            val line = pathOf(g.next)
            canvas.drawPath(line, nextShadow)
            canvas.drawPath(line, next)
        }

        // Two rails where the white arrow will be: it must stay visible between them up to its tip,
        // for the player and for AimReader.
        val (from, to) = g.shot
        val angle = atan2(to.y - from.y, to.x - from.x)
        val leg = hypot(to.x - from.x, to.y - from.y)
        val arrow = hypot(g.target.x - from.x, g.target.y - from.y)
        fun along(distance: Float, side: Float = 0f) = PointF(
            from.x + distance * cos(angle) - side * sin(angle), from.y + distance * sin(angle) + side * cos(angle)
        )
        val pieces = listOf(g.ballRadius + 14f to arrow - TARGET_RADIUS - 5f, arrow + TARGET_RADIUS + 5f to minOf(leg, g.longest))
        for (paint in listOf(railShadow, rail)) for ((start, end) in pieces) if (end > start) for (side in listOf(-1, 1)) {
            val a = along(start, side * (g.ballRadius + 1f))
            val b = along(end, side * (g.ballRadius + 1f))
            canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
        val rest = if (leg > g.longest) listOf(along(g.longest)) + g.shot.drop(1) else g.shot.drop(1)
        if (rest.size > 1) {
            val line = pathOf(rest)
            canvas.drawPath(line, pathShadow)
            canvas.drawPath(line, path)
        }
        if (g.stops) canvas.drawCircle(g.shot.last().x, g.shot.last().y, 18f, path)

        if (!g.aiming) canvas.drawCircle(from.x, from.y, g.ballRadius + 7f, ballRing)
        // Open where the arrow comes from, and where it goes when it is too long.
        val opening = angle * 180 / PI.toFloat()
        val r = TARGET_RADIUS
        val box = RectF(g.target.x - r, g.target.y - r, g.target.x + r, g.target.y + r)
        for (paint in listOf(targetShadow, if (g.aligned) targetGood else target)) for (half in listOf(0f, 180f)) {
            canvas.drawArc(box, opening + half + 38f, 104f, false, paint)
        }
    }

    private fun drawFour(canvas: Canvas, f: FourDrawing) {
        val r = f.cellRadius
        for (x in f.avoid) {
            val y = f.gridTop - r * 0.7f
            val s = r * 0.32f
            canvas.drawLine(x - s, y - s, x + s, y + s, cross)
            canvas.drawLine(x - s, y + s, x + s, y - s, cross)
        }
        // A big arrow over the column, and a ring where the piece will land.
        val tip = f.gridTop - r * 0.25f
        canvas.drawPath(Path().apply {
            moveTo(f.landing.x, tip)
            lineTo(f.landing.x - r * 0.85f, tip - r)
            lineTo(f.landing.x - r * 0.35f, tip - r)
            lineTo(f.landing.x - r * 0.35f, tip - r * 2.1f)
            lineTo(f.landing.x + r * 0.35f, tip - r * 2.1f)
            lineTo(f.landing.x + r * 0.35f, tip - r)
            lineTo(f.landing.x + r * 0.85f, tip - r)
            close()
        }, pick)
        // The middle of the cell stays untouched: this is where pieces are recognized.
        ballRing.strokeWidth = r * 0.22f
        canvas.drawCircle(f.landing.x, f.landing.y, r * 0.95f, ballRing)
        ballRing.strokeWidth = 5f
        for (p in f.mine) canvas.drawCircle(p.x, p.y, r * 0.9f, targetGood)
        for (p in f.theirs) canvas.drawCircle(p.x, p.y, r * 0.9f, cross)
    }

    /** Around the two dots and what joins them, which stays untouched: that is where lines are recognized. */
    private fun drawBox(canvas: Canvas, b: BoxDrawing) {
        for ((from, to) in b.known) canvas.drawLine(from.x, from.y, to.x, to.y, cross)
        val r = b.pitch * 0.263f
        val around = RectF(minOf(b.from.x, b.to.x) - r, minOf(b.from.y, b.to.y) - r, maxOf(b.from.x, b.to.x) + r, maxOf(b.from.y, b.to.y) + r)
        linkShadow.strokeWidth = b.pitch * 0.066f
        link.strokeWidth = b.pitch * 0.042f
        canvas.drawRoundRect(around, r, r, linkShadow)
        canvas.drawRoundRect(around, r, r, link)
    }

    /** Around the tiles and between them: what is on them must stay visible, for the player and for WordDetector. */
    private fun drawWord(canvas: Canvas, w: WordDrawing) {
        val r = w.radius
        for ((i, p) in w.path.withIndex()) {
            linkShadow.strokeWidth = r * 0.2f
            canvas.drawCircle(p.x, p.y, r * 1.07f, linkShadow)
            val ring = if (i == 0) link else wordLink
            ring.strokeWidth = r * 0.13f
            canvas.drawCircle(p.x, p.y, r * 1.07f, ring)
        }
        for ((a, b) in w.path.zipWithNext()) {
            val angle = atan2(b.y - a.y, b.x - a.x)
            fun at(distance: Float, side: Float) = PointF(
                a.x + distance * cos(angle) - side * sin(angle), a.y + distance * sin(angle) + side * cos(angle)
            )
            val end = hypot(b.x - a.x, b.y - a.y) - r * 0.97f
            val arrow = Path().apply {
                val corners = listOf(
                    at(r * 0.97f, r * 0.15f), at(end - r * 0.5f, r * 0.15f), at(end - r * 0.5f, r * 0.42f), at(end, 0f),
                    at(end - r * 0.5f, -r * 0.42f), at(end - r * 0.5f, -r * 0.15f), at(r * 0.97f, -r * 0.15f)
                )
                moveTo(corners[0].x, corners[0].y)
                for (c in corners.drop(1)) lineTo(c.x, c.y)
                close()
            }
            linkShadow.strokeWidth = r * 0.12f
            canvas.drawPath(arrow, linkShadow)
            canvas.drawPath(arrow, wordArrow)
        }
        // In which order: the start is green.
        label.textSize = r * 0.42f
        for ((i, p) in w.path.withIndex()) {
            val x = p.x - r * 0.42f
            val y = p.y + r * 0.95f
            canvas.drawCircle(x, y, r * 0.33f, fill(dark))
            canvas.drawCircle(x, y, r * 0.28f, if (i == 0) fill(link.color) else wordArrow)
            canvas.drawText("${i + 1}", x, y + r * 0.15f, label)
        }
        label.textSize = sp(13f)
    }

    private fun drawLane(canvas: Canvas, l: LaneDrawing) {
        val length = hypot(l.to.x - l.from.x, l.to.y - l.from.y)
        val angle = atan2(l.to.y - l.from.y, l.to.x - l.from.x)
        // It gets smaller with the distance, like everything else there.
        fun at(way: Float, side: Float): PointF {
            val width = (l.radius + (l.endRadius - l.radius) * way) * side
            return PointF(l.from.x + way * length * cos(angle) - width * sin(angle), l.from.y + way * length * sin(angle) + width * cos(angle))
        }
        val start = l.radius * 1.15f / length
        val end = 1 - l.endRadius * 1.1f / length
        val strip = pathOf(listOf(at(start, -0.34f), at(end, -0.34f), at(end, 0.34f), at(start, 0.34f))).apply { close() }
        canvas.drawPath(strip, fill(Color.argb(95, 50, 255, 80)))
        canvas.drawPath(strip, stroke(green, 3f))
        // Arrows on the way, closer to each other further away.
        var way = start + 0.05f
        while (way < end - 0.02f) {
            val size = 0.22f * (l.radius + (l.endRadius - l.radius) * way) / length
            val arrow = pathOf(listOf(at(way, -0.24f), at(way + size, 0f), at(way, 0.24f)))
            canvas.drawPath(arrow, stroke(Color.WHITE, maxOf(2.5f, 0.09f * (l.radius + (l.endRadius - l.radius) * way))))
            way += 4.5f * size
        }
        ballRing.strokeWidth = 5f
        canvas.drawCircle(l.from.x, l.from.y, l.radius * 1.1f, ballRing)
        targetShadow.strokeWidth = 7f
        target.strokeWidth = 4f
        canvas.drawCircle(l.to.x, l.to.y, l.endRadius, targetShadow)
        canvas.drawCircle(l.to.x, l.to.y, l.endRadius, target)
        targetShadow.strokeWidth = 11f
        target.strokeWidth = 6f
    }

    /**
     * The dots that the game shows have to be between two lines, and its ghost in the ring. No bright
     * colors: BayDetector would take them for bubbles.
     */
    private fun drawBay(canvas: Canvas, b: BayDrawing) {
        val r = b.radius
        val color = if (b.good) Color.rgb(170, 255, 190) else Color.rgb(245, 245, 255)
        // From above the slingshot to the edge of the last place.
        val start = b.way[0]
        val first = b.way[1]
        val length = hypot(first.x - start.x, first.y - start.y)
        val from = PointF(start.x + (first.x - start.x) * 1.5f * r / length, start.y + (first.y - start.y) * 1.5f * r / length)
        val before = b.way[b.way.size - 2]
        val last = b.way.last()
        val rest = hypot(last.x - before.x, last.y - before.y)
        val end = PointF(last.x + (before.x - last.x) * r / rest, last.y + (before.y - last.y) * r / rest)
        val line = pathOf(listOf(from) + b.way.subList(1, b.way.size - 1) + end)
        fun side(paint: Paint, width: Float) = paint.apply { strokeWidth = width }
        canvas.drawPath(line, side(stroke(Color.argb(150, 14, 24, 50), 1f), r * 0.86f))
        canvas.drawPath(line, side(stroke(color, 1f), r * 0.66f))
        canvas.drawPath(line, side(stroke(Color.rgb(74, 96, 128), 1f), r * 0.48f))
        linkShadow.strokeWidth = r * 0.36f
        canvas.drawCircle(last.x, last.y, r * 0.95f, linkShadow)
        canvas.drawCircle(last.x, last.y, r * 0.95f, stroke(color, r * 0.2f))
        // Where to put the finger.
        linkShadow.strokeWidth = r * 0.34f
        canvas.drawCircle(b.aim.x, b.aim.y, r * 0.6f, linkShadow)
        canvas.drawCircle(b.aim.x, b.aim.y, r * 0.6f, stroke(Color.WHITE, r * 0.18f))
        canvas.drawCircle(b.aim.x, b.aim.y, r * 0.2f, fill(Color.WHITE))
    }

    /** Numbers on the corners of the keys: the next one is green. */
    private fun drawSpell(canvas: Canvas, s: SpellDrawing) {
        s.grid?.let {
            val corner = it.width() * 0.11f
            linkShadow.strokeWidth = sp(5f)
            link.strokeWidth = sp(3.5f)
            canvas.drawRoundRect(it, corner, corner, linkShadow)
            canvas.drawRoundRect(it, corner, corner, link)
        }
        val numbers = s.keys.indices.groupBy { s.keys[it] }
        // The green one is over the others.
        for ((key, order) in numbers.entries.reversed()) {
            val isNext = order[0] == 0
            val corner = key.height() * 0.12f
            linkShadow.strokeWidth = key.height() * 0.11f
            canvas.drawRoundRect(key, corner, corner, linkShadow)
            val line = if (isNext) link else wordLink
            line.strokeWidth = key.height() * 0.07f
            canvas.drawRoundRect(key, corner, corner, line)
            if (s.first + order.last() > SpellWords.LENGTH) continue
            val text = order.joinToString("·") { "${s.first + it}" }
            val r = key.height() * 0.16f
            label.textSize = r * 1.5f
            val half = maxOf(r, label.measureText(text) / 2 + r * 0.4f)
            val badge = RectF(key.centerX() - half, key.top - r, key.centerX() + half, key.top + r)
            canvas.drawRoundRect(badge, r, r, fill(line.color))
            canvas.drawText(text, badge.centerX(), badge.centerY() + r * 0.53f, label)
        }
        label.textSize = sp(13f)
    }

    /** Around them, never on them: they must stay readable, for the player and for our detectors. */
    private fun drawPick(canvas: Canvas, p: PickDrawing) {
        fun frame(area: RectF, color: Paint) {
            val margin = if (p.onBoard) -sp(BoardCover.FRAME_INSET) else sp(3.5f)
            val around = RectF(area).apply { inset(-margin, -margin) }
            linkShadow.strokeWidth = sp(if (p.onBoard) BoardCover.FRAME_SHADOW else 6.5f)
            color.strokeWidth = sp(if (p.onBoard) BoardCover.FRAME_WIDTH else 4f)
            canvas.drawRoundRect(around, p.corner + margin, p.corner + margin, linkShadow)
            canvas.drawRoundRect(around, p.corner + margin, p.corner + margin, color)
        }
        p.to?.let { to ->
            frame(to, wordLink)
            if (p.onBoard) (listOf(p.from) + p.stops + to).zipWithNext { a, b -> drawMove(canvas, a, b) } else drawLift(canvas, p.from, to)
        }
        frame(p.from, link)
        for (k in p.known) {
            canvas.drawRoundRect(k.area, p.corner, p.corner, cross.apply { strokeWidth = sp(1.5f) })
            canvas.drawText(k.name, k.area.centerX(), k.area.centerY(), label)
        }
        cross.strokeWidth = 9f
    }

    /** From the top of something to the nearest side of something above it. */
    private fun drawLift(canvas: Canvas, from: RectF, to: RectF) {
        val start = PointF(from.centerX(), from.top - sp(6f))
        val end = PointF(to.centerX(), to.bottom + sp(6f))
        if (end.y <= start.y) drawArrow(canvas, start, end)
    }

    /** From a square to another one, without hiding what is on them. */
    private fun drawMove(canvas: Canvas, from: RectF, to: RectF) {
        val x = to.centerX() - from.centerX()
        val y = to.centerY() - from.centerY()
        val away = from.width() * BoardCover.ASIDE / hypot(x, y)
        drawArrow(
            canvas, PointF(from.centerX() + x * away, from.centerY() + y * away), PointF(to.centerX() - x * away, to.centerY() - y * away)
        )
    }

    private fun drawArrow(canvas: Canvas, start: PointF, end: PointF) {
        val length = hypot(end.x - start.x, end.y - start.y)
        if (length < sp(BoardCover.SHORTEST_ARROW)) return
        val angle = atan2(end.y - start.y, end.x - start.x)
        fun at(distance: Float, side: Float) = PointF(
            start.x + distance * cos(angle) - side * sin(angle), start.y + distance * sin(angle) + side * cos(angle)
        )
        // On a board, what this hides has to be known.
        val tail = sp(BoardCover.TAIL)
        val body = sp(BoardCover.NECK)
        val head = sp(BoardCover.HEAD)
        val neck = length - sp(BoardCover.HEAD_LENGTH)
        val arrow = pathOf(listOf(
            at(0f, tail), at(neck, body), at(neck, head), at(length, 0f), at(neck, -head), at(neck, -body), at(0f, -tail)
        )).apply { close() }
        linkShadow.strokeWidth = sp(BoardCover.ARROW_SHADOW)
        canvas.drawPath(arrow, linkShadow)
        canvas.drawPath(arrow, wordArrow)
    }

    /**
     * Two thin lines on both sides of where the white line of the game has to be, and a ring around
     * where its own ring has to be: both stay visible, for the player and for PoolDetector.
     */
    private fun drawPool(canvas: Canvas, p: PoolDrawing) {
        val r = p.radius
        val color = if (p.good) link else wordLink
        fun line(a: PointF, b: PointF, side: Float, skipA: Float, skipB: Float, paint: Paint) {
            val length = hypot(b.x - a.x, b.y - a.y)
            if (length <= skipA + skipB) return
            val c = (b.x - a.x) / length
            val s = (b.y - a.y) / length
            canvas.drawLine(a.x + c * skipA - s * side, a.y + s * skipA + c * side, b.x - c * skipB - s * side, b.y - s * skipB + c * side, paint)
        }
        fun both(width: Float, paint: Paint, draw: (Paint) -> Unit) {
            linkShadow.strokeWidth = r * (width + 0.12f)
            paint.strokeWidth = r * width
            draw(linkShadow)
            draw(paint)
        }
        // What the cue ball does next, thin; then the ball that goes in, as far as its pocket.
        next.strokeWidth = r * 0.14f
        nextShadow.strokeWidth = r * 0.26f
        if (p.after.size > 1) for (paint in listOf(nextShadow, next)) {
            canvas.drawPath(pathOf(p.after), paint)
            canvas.drawCircle(p.after.last().x, p.after.last().y, r * 0.5f, paint)
        }
        next.strokeWidth = 4f
        nextShadow.strokeWidth = 7f
        both(0.2f, link) { paint ->
            for ((i, leg) in p.route.zipWithNext().withIndex()) line(leg.first, leg.second, 0f, if (i == 0) r * 1.35f else 0f, 0f, paint)
            p.route.firstOrNull()?.let { canvas.drawCircle(it.x, it.y, r * 1.28f, paint) }
            p.pocket?.let { canvas.drawCircle(it.x, it.y, r * 2.75f, paint) }
        }
        val start = p.place ?: p.cue
        both(0.13f, color) { paint ->
            for ((i, leg) in (listOf(start) + p.aimed).zipWithNext().withIndex()) for (side in listOf(-0.66f, 0.66f)) {
                line(leg.first, leg.second, side * r, if (i == 0) r * 1.5f else 0f, if (i == p.aimed.size - 1) r * 1.3f else 0f, paint)
            }
        }
        both(0.22f, color) { paint -> p.aimed.lastOrNull()?.let { canvas.drawCircle(it.x, it.y, r * 1.36f, paint) } }
        p.place?.let { place ->
            both(0.25f, link) { paint -> canvas.drawCircle(place.x, place.y, r * 1.4f, paint) }
        }
        p.power?.let { at ->
            // On both sides of the bar: the stick moves in the middle of it.
            for (side in listOf(-1, 1)) {
                val x = at.x + side * r * 1.85f
                val arrow = pathOf(listOf(PointF(x, at.y), PointF(x + side * r * 1.1f, at.y - r * 0.75f), PointF(x + side * r * 1.1f, at.y + r * 0.75f))).apply { close() }
                linkShadow.strokeWidth = r * 0.25f
                canvas.drawPath(arrow, linkShadow)
                canvas.drawPath(arrow, pick)
            }
        }
        for ((at, name) in p.known) canvas.drawText(name, at.x + r * 1.5f, at.y - r, label)
    }

    private fun drawBank(canvas: Canvas, b: BankDrawing) {
        if (b.landings.isNotEmpty()) drawLandings(canvas, b)
        for ((area, margin) in listOf(b.button to sp(5f), b.square to -sp(2f))) if (area != null) {
            val around = RectF(area).apply { inset(-margin, -margin) }
            linkShadow.strokeWidth = sp(7f)
            link.strokeWidth = sp(4f)
            canvas.drawRoundRect(around, sp(6f), sp(6f), linkShadow)
            canvas.drawRoundRect(around, sp(6f), sp(6f), link)
        }
    }

    /** The numbers of the die where they lead, and what happens there in a table. */
    private fun drawLandings(canvas: Canvas, b: BankDrawing) {
        fun number(l: BankDrawing.Landing, x: Float, y: Float) {
            canvas.drawCircle(x, y, sp(10f), pathShadow.apply { style = Paint.Style.FILL })
            pathShadow.style = Paint.Style.STROKE
            canvas.drawCircle(x, y, sp(8.5f), fill(when (l.mood) {
                BankDrawing.Mood.GOOD -> Color.rgb(0, 150, 65)
                BankDrawing.Mood.CALM -> Color.rgb(100, 100, 100)
                BankDrawing.Mood.BAD -> Color.rgb(215, 40, 30)
            }))
            canvas.drawText("${l.die}", x, y + sp(4.5f), label)
        }
        for (l in b.landings) number(l, l.at.x, l.at.y)

        val names = b.landings.maxOf { label.measureText(it.name) }
        val half = (sp(56f) + names + b.landings.maxOf { cell.measureText(it.text) }) / 2
        val row = sp(24f)
        val height = (row * b.landings.size + sp(36f)) / 2
        val x = b.middle.centerX()
        val y = b.middle.centerY()
        canvas.save()
        val fit = minOf(1f, b.middle.width() / 2 / half, b.middle.height() / 2 / height)
        canvas.scale(fit, fit, x, y)
        canvas.drawRoundRect(x - half, y - height, x + half, y + height, sp(12f), sp(12f), panel)
        canvas.drawText("Si le dé fait…", x, y - height + sp(20f), label)
        for ((i, l) in b.landings.withIndex()) {
            val middle = y - height + sp(30f) + row * (i + 0.5f)
            number(l, x - half + sp(20f), middle)
            canvas.drawText(l.name, x - half + sp(36f) + label.measureText(l.name) / 2, middle + sp(4.5f), label)
            canvas.drawText(l.text, x - half + sp(46f) + names, middle + sp(4.5f), cell)
        }
        canvas.restore()
    }

    private fun drawNote(canvas: Canvas, x: Float, y: Float, note: String) {
        val half = subtitle.measureText(note) / 2 + sp(8f)
        val fit = minOf(0.75f, width / 2f / half)
        canvas.save()
        canvas.scale(fit, fit, x, y)
        canvas.drawRect(x - half, y - sp(14f), x + half, y + sp(6f), panel)
        canvas.drawText(note, x, y, subtitle)
        canvas.restore()
    }

    private fun drawText(canvas: Canvas, x: Float, y: Float, line: String, detail: String?, good: Boolean, pieces: Pair<Int, Int> = 0 to 0) {
        title.color = if (good) Color.rgb(90, 255, 120) else Color.WHITE
        val details = detail.orEmpty().split('\n').filter { it.isNotEmpty() }
        val icon = sp(34f)
        val beside = if (pieces == 0 to 0) 0f else icon + sp(4f)
        val half = maxOf(title.measureText(line), details.maxOfOrNull { subtitle.measureText(it) } ?: 0f) / 2 + sp(14f) + beside
        val height = sp(18f) + details.size * sp(9.5f)
        canvas.save()
        // Large letters chosen in the settings of the phone.
        val fit = minOf(1f, width / 2f / half)
        canvas.scale(fit, fit, x, y)
        canvas.drawRoundRect(x - half, y - height, x + half, y + height, sp(12f), sp(12f), panel)
        val top = y - details.size * sp(9.5f)
        canvas.drawText(line, x, top + sp(7f), title)
        for ((i, text) in details.withIndex()) canvas.drawText(text, x, top + sp(25.5f + 18f * i), subtitle)
        if (pieces.first != 0) pieceIcon.draw(canvas, pieces.first, x - half + sp(8f) + icon / 2, y, icon)
        if (pieces.second != 0) pieceIcon.draw(canvas, pieces.second, x + half - sp(8f) - icon / 2, y, icon)
        canvas.restore()
    }

    private fun pathOf(points: List<PointF>) = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (p in points.drop(1)) lineTo(p.x, p.y)
    }

    private companion object {
        const val TARGET_RADIUS = 22f
    }
}
