package com.watamote.plato

import android.graphics.RectF
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.Chess
import com.watamote.plato.core.ChessAdvice
import com.watamote.plato.core.ChessBoard
import com.watamote.plato.core.ChessBrain
import com.watamote.plato.core.ChessDetector
import com.watamote.plato.core.ChessEngine
import com.watamote.plato.core.ChessGrid
import com.watamote.plato.core.ChessLooks
import com.watamote.plato.core.ChessSight
import com.watamote.plato.core.ChessTracker
import com.watamote.plato.core.DraughtsDetector
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import kotlin.math.abs
import kotlin.math.hypot

/** "Échecs". Stockfish chooses the moves: it is in the APK as a program of its own, see [ChessEngine]. */
class ChessGame(host: Host) : Game(host) {
    override val kind = GameKind.CHESS

    private val brain = ChessBrain(
        ChessEngine(
            listOf(host.context.applicationInfo.nativeLibraryDir + "/libstockfish.so"),
            (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        ), host::later
    )
    private val tracker = ChessTracker()
    private val places = Memo<ChessGrid?>()
    private val sights = Memo<ChessSight?>()
    private var looks = ChessLooks.USUAL
    private val presence = Presence()
    /** In the frame, then in [part] with every pixel of the screen. */
    private var grid: ChessGrid? = null
    private var part = Area(0, 0, 0, 0)
    private var sharpGrid: ChessGrid? = null
    private var mySide = 0
    private var isRight = true
    private var lookedAt = 0L
    private var isWarm = false
    private var toldTrouble = false

    /** What is on screen now: the board and the best move there. */
    private var shown: ChessBoard? = null
    private var advice: ChessAdvice? = null
    /** Squares that our drawing hides. */
    private var hidden = emptySet<Int>()
    private var overSince = 0L
    private var changedSince = 0L

    /** The whole board is read each time. */
    override val pace = 80L

    override val area get() = grid?.let { Area(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }

    override fun placeForText(frame: Frame) = find(frame)?.let(::textY)

    private fun textY(g: ChessGrid) = g.bottom + 78f

    override fun look(sight: Sight, asked: Boolean): Look {
        val turn = sight.turn
        // What they play is worth seeing at once, to think about the answer; but there is no hurry.
        if (turn == null && !asked && sight.time - lookedAt < if (grid == null) SEARCH_MS else THEIR_TURN_MS) return Look.ABSENT
        lookedAt = sight.time
        val frame = sight.frame ?: return Look.ABSENT
        val found = find(frame)
        if (found !== grid) {
            grid = found
            sharpGrid = null
        }
        if (found == null) return Look.ABSENT
        if (!isWarm) {
            isWarm = true
            brain.warmUp()
        }
        val waiting = if (turn == null) Look.ABSENT else Look.MOVING
        // The user looks at the earlier moves.
        if (!ChessDetector.isLive(frame, found)) return waiting
        if (turn != null) isRight = turn.x > frame.width / 2
        val now = read(sight, found) ?: return waiting
        return when (tracker.see(now, turn != null, sight.time)) {
            ChessTracker.State.MINE -> {
                toldTrouble = false
                Look.READY
            }
            ChessTracker.State.THEIRS -> {
                tracker.board?.let(brain::expect)
                Look.ABSENT
            }
            ChessTracker.State.MOVING -> waiting
            ChessTracker.State.LOST -> {
                if (!toldTrouble && turn != null) {
                    toldTrouble = true
                    host.message("Je n'arrive pas à lire les pièces", textY(found))
                }
                waiting
            }
        }
    }

    /** Draughts are played on the same board. */
    private fun find(frame: Frame) = places.of(frame, grid) { ChessDetector.find(frame, grid)?.takeIf { DraughtsDetector.read(frame, it) == null } }

    private fun read(sight: Sight, g: ChessGrid): ChessSight? {
        val width = Frame.WORK_WIDTH
        val header = sight.sharp(Area(0, 0, width, HEADER)) ?: return null
        val side = ChessDetector.mySide(header, header.width, isRight)
        part = Area((g.left - 2).toInt().coerceAtLeast(0), (g.top - 2).toInt(), (g.right + 3).toInt().coerceAtMost(width), (g.bottom + 3).toInt())
        val sharp = sight.sharp(part) ?: return null
        val place = sharpGrid ?: ChessDetector.adjust(
            sharp, g.scaled(host.scale).from((part.left * host.scale).toInt(), (part.top * host.scale).toInt())
        ).also { sharpGrid = it }

        fun with(looks: ChessLooks): ChessSight? {
            val now = ChessDetector.read(sharp, place, side, looks) ?: return null
            // Without the header, the pieces only tell my color for sure when the game starts.
            return if (side != 0 || mySide == 0 || now.isStart || now.mySide == mySide) now else ChessDetector.read(sharp, place, mySide, looks)
        }
        var now = with(looks)
        if (now == null || !now.isSure) {
            // Other pieces than the last time: the usual ones, or new ones that can be learned at the start.
            val known = with(ChessLooks.USUAL)
            if (known != null && known.isSure) {
                looks = ChessLooks.USUAL
                now = known
            } else ChessDetector.learn(sharp, place, side)?.let {
                looks = it
                now = with(it)
            }
        }
        return now?.also { if (side != 0 || it.isStart) mySide = it.mySide }
    }

    override fun think(asked: Boolean) {
        val board = tracker.board ?: return host.rest()
        val left = host.grabSharp(Area(0, 0, Frame.WORK_WIDTH, HEADER))?.let { ChessDetector.clock(it, it.width, isRight) }
        val best = brain.advise(board, ChessBrain.millis(left)) ?: return host.rest()
        Log.d(TAG, "chess: $board, clock $left, ${Chess.text(best.move)} ${best.score} at depth ${best.depth}${if (best.isStrong) "" else ", without Stockfish"}")
        host.present(this) { show(board.replayed(), best) }
    }

    private fun show(board: ChessBoard, a: ChessAdvice) {
        val grid = grid ?: return host.reset()
        overSince = 0
        changedSince = 0
        presence.start()
        shown = board
        advice = a
        val from = Chess.from(a.move)
        val to = Chess.to(a.move)
        hidden = (0 until 64).filterTo(HashSet()) { it == from || it == to || isCrossed(from, to, it) }
        val (title, detail) = describe(board, a)
        val content = OverlayContent(
            title = title, subtitle = detail, textY = textY(grid) * host.scale,
            good = a.mateIn > 0 || a.gain > 0 || a.score >= WINNING,
            pick = PickDrawing(
                place(grid, from), place(grid, to), grid.pitch * 0.12f * host.scale,
                known = if (host.debug) (0 until 64).filter { board[it] != 0 }.map { PickDrawing.Known(place(grid, it), letter(board[it])) } else emptyList(),
                onBoard = true
            ),
            notes = if (host.debug) listOf(host.timing, "${Chess.text(a.move)}, ${a.score}, profondeur ${a.depth}", board.fen()) else emptyList()
        )
        host.ui { show(content) }
        brain.expect(board.replayed().also { it.play(a.move) })
    }

    /** Whether the arrow goes over this square. */
    private fun isCrossed(from: Int, to: Int, square: Int): Boolean {
        val x = (Chess.file(to) - Chess.file(from)).toFloat()
        val y = (Chess.rank(to) - Chess.rank(from)).toFloat()
        val px = Chess.file(square) - Chess.file(from)
        val py = Chess.rank(square) - Chess.rank(from)
        val along = ((px * x + py * y) / (x * x + y * y)).coerceIn(0f, 1f)
        return hypot(px - along * x, py - along * y) < 0.8f
    }

    private fun place(g: ChessGrid, square: Int): RectF {
        val middle = screen(g.center(square, mySide))
        val half = g.pitch / 2 * host.scale
        return RectF(middle.x - half, middle.y - half, middle.x + half, middle.y + half)
    }

    private fun letter(piece: Int) = "PCFTDR"[abs(piece) - 1].toString().let { if (piece > 0) it else it.lowercase() }

    private fun describe(board: ChessBoard, a: ChessAdvice): Pair<String, String> {
        val from = Chess.from(a.move)
        val to = Chess.name(Chess.to(a.move))
        val piece = NAMES[abs(board[from])]
        val promotion = Chess.promotion(a.move)
        val isCastling = board.isCastling(a.move)
        val isCheck = board.replayed().also { it.play(a.move) }.isCheck
        val title = when {
            isCastling -> if (Chess.to(a.move) > from) "Petit roque" else "Grand roque"
            promotion != 0 -> "Pion en $to"
            board.taken(a.move) != 0 -> "$piece prend en $to"
            else -> "$piece en $to"
        } + if (a.mateIn == 1) " : échec et mat !" else ""
        val why = listOfNotNull(
            when {
                isCastling -> "Roque : touche le roi puis $to"
                promotion != 0 -> "Promotion : choisis ${CHOICES[promotion]}"
                else -> null
            },
            when {
                a.mateIn == 1 -> null
                a.mateIn > 1 -> "Mat en ${a.mateIn}"
                // At the beginning a pawn comes and goes: that is only worth telling when it is taken now, or when it counts.
                a.gain > 0 && a.score > -EVEN && (a.gain > 1 || a.score >= 2 * EVEN || board.taken(a.move) != 0) -> "Tu gagnes ${worth(a.gain)}"
                isCheck -> "Échec"
                a.score >= WINNING -> "Position gagnante"
                a.score >= EVEN -> "Tu as l'avantage"
                a.score > -EVEN -> "Meilleur coup"
                else -> "Meilleure défense"
            },
            if (a.isStrong) null else "moteur de secours"
        )
        return title to (listOf("${Chess.name(from)} → $to") + why).joinToString(" · ")
    }

    private fun worth(gain: Int) = when {
        gain >= 9 -> "une dame"
        gain >= 5 -> "une tour"
        gain >= 3 -> "une pièce"
        gain == 2 -> "deux pions"
        else -> "un pion"
    }

    override fun follow(sight: Sight) {
        val best = advice ?: return host.reset()
        val board = shown ?: return host.reset()
        if (sight.turn == null) {
            if (overSince == 0L) overSince = sight.time
            if (sight.time - overSince >= OVER_MS) played()
            return
        }
        overSince = 0
        // The choice of the new piece may hide the board: this must stay until it is done.
        if (Chess.promotion(best.move) != 0) return
        val frame = sight.frame ?: return
        val found = find(frame)
        if (presence.isGone(found != null, sight.time)) return host.reset()
        // They can answer so fast that the header does not change for long enough to be seen.
        val now = found?.takeIf { it === grid }?.let { read(sight, it) } ?: return
        val hasChanged = (0 until 64).any { it !in hidden && it !in now.unclear && now.squares[it].compareTo(0) != board[it].compareTo(0) }
        if (!hasChanged) changedSince = 0
        else if (changedSince == 0L) changedSince = sight.time
        else if (sight.time - changedSince >= CHANGED_MS) played()
    }

    private fun played() {
        advice = null
        host.reset()
    }

    override fun close() = brain.close()

    private companion object {
        const val TAG = "PlatoHelper"
        /** Lines of the frame above the board that tell who plays and how much time is left. */
        const val HEADER = 84
        const val SEARCH_MS = 200L
        const val THEIR_TURN_MS = 100L
        const val OVER_MS = 60L
        const val CHANGED_MS = 200L
        /** In hundredths of a pawn. */
        const val EVEN = 80
        const val WINNING = 400
        val NAMES = listOf("", "Pion", "Cavalier", "Fou", "Tour", "Dame", "Roi")
        val CHOICES = listOf("", "", "le cavalier", "le fou", "la tour", "la dame")
    }
}
