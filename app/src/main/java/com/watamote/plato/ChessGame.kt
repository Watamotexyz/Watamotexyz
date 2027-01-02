package com.watamote.plato

import android.os.SystemClock
import android.util.Log
import com.watamote.plato.core.Area
import com.watamote.plato.core.BoardCover
import com.watamote.plato.core.Chess
import com.watamote.plato.core.ChessAdvice
import com.watamote.plato.core.ChessBoard
import com.watamote.plato.core.ChessBrain
import com.watamote.plato.core.ChessDetector
import com.watamote.plato.core.ChessEngine
import com.watamote.plato.core.ChessGrid
import com.watamote.plato.core.ChessLooks
import com.watamote.plato.core.ChessReader
import com.watamote.plato.core.ChessSight
import com.watamote.plato.core.ChessTracker
import com.watamote.plato.core.DraughtsDetector
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Memo
import kotlin.math.abs

/** "Échecs". Stockfish chooses the moves: it is in the APK as a program of its own, see [ChessEngine]. */
class ChessGame(host: Host) : BoardGame(host) {
    override val kind = GameKind.CHESS

    private val brain = ChessBrain(
        ChessEngine(
            listOf(host.context.applicationInfo.nativeLibraryDir + "/libstockfish.so"),
            (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        ), host::later
    )
    private val tracker = ChessTracker()
    private val reader = ChessReader()
    private val sides = Memo<Int>()
    private var looks = ChessLooks.USUAL
    /** The [part] of the frame around a board, and the [place] of that board in there, with every pixel of the screen. */
    private var partOf: ChessGrid? = null
    private var part = Area(0, 0, 0, 0)
    private var place: ChessGrid? = null
    private var mySide = 0
    /** Since when some pieces look like none that we know, and when we last tried other ones. */
    private var oddSince = 0L
    private var triedAt = 0L
    private var isWarm = false
    private var toldTrouble = false

    /** What is on screen now: the board and the best move there. */
    private var shown: ChessBoard? = null
    private var advice: ChessAdvice? = null

    override val version get() = tracker.version

    /** Draughts are played on the same board. */
    override fun find(frame: Frame) = ChessDetector.find(frame)?.takeIf { DraughtsDetector.read(frame, it) == null }

    override fun isThere(sight: Sight, grid: ChessGrid) = board(sight, grid)?.let { ChessDetector.isThere(it, place!!) } == true

    override fun isMyTurn(frame: Frame, grid: ChessGrid, end: Int) = ChessDetector.isMyTurn(frame, grid, end)

    /** The board with every pixel of the screen. */
    private fun board(sight: Sight, g: ChessGrid): Frame? {
        if (g !== partOf) {
            partOf = g
            part = Area((g.left - 2).toInt().coerceAtLeast(0), (g.top - 2).toInt(), (g.right + 3).toInt().coerceAtMost(Frame.WORK_WIDTH), (g.bottom + 3).toInt())
            place = null
        }
        val sharp = sight.sharp(part) ?: return null
        if (place == null) {
            place = ChessDetector.adjust(sharp, g.scaled(host.scale).from((part.left * host.scale).toInt(), (part.top * host.scale).toInt()))
        }
        return sharp
    }

    override fun see(sight: Sight, grid: ChessGrid, isMyTurn: Boolean, covers: List<BoardCover>): State {
        if (!isWarm) {
            isWarm = true
            brain.warmUp()
        }
        val now = read(sight, grid, covers)
        if (now == null || now.unclear.size >= ODD) {
            // Another game can begin on the same board.
            if (covers.isEmpty() && sight.frame?.let { DraughtsDetector.read(it, grid) } != null) return State.OTHER
            if (now == null) return State.MOVING
        }
        return when (tracker.see(now, isMyTurn, sight.time)) {
            ChessTracker.State.MINE -> State.MINE.also { toldTrouble = false }
            ChessTracker.State.THEIRS -> State.THEIRS
            ChessTracker.State.MOVING -> State.MOVING
            ChessTracker.State.LOST -> State.LOST
        }
    }

    override fun onLost(grid: ChessGrid) {
        if (toldTrouble) return
        toldTrouble = true
        host.message("Je n'arrive pas à lire les pièces", textY(grid))
    }

    override fun expect() {
        tracker.board?.let { brain.expect(it, it.side == mySide) }
    }

    private fun read(sight: Sight, g: ChessGrid, covers: List<BoardCover>): ChessSight? {
        val above = sight.sharp(header) ?: return null
        val side = sides.of(above, isRight, lower) { ChessDetector.mySide(above, above.width, isRight, lower) }
        val sharp = board(sight, g) ?: return null
        val place = place!!

        // Without the header, the pieces only tell my color for sure when the game starts.
        fun with(looks: ChessLooks) = reader.read(sharp, place, if (side != 0) side else mySide, looks, covers)
        var now = with(looks)
        // What moves is odd for a moment; pieces that stay odd are other ones than the last time.
        if (now != null && now.unclear.size < ODD) oddSince = 0
        else if (oddSince == 0L) oddSince = sight.time
        if (oddSince != 0L && covers.isEmpty() && sight.time - oddSince >= ODD_MS && sight.time - triedAt >= TRY_MS) {
            triedAt = sight.time
            // The usual ones, or new ones that can be learned when a game starts.
            val known = if (looks === ChessLooks.USUAL) null else with(ChessLooks.USUAL)
            if (known != null && known.isSure) {
                looks = ChessLooks.USUAL
                now = known
            } else ChessDetector.learn(sharp, place, side)?.let {
                looks = it
                now = with(it)
            }
        }
        if (now?.isStart == true && side == 0 && mySide != 0) now = reader.read(sharp, place, 0, looks, covers)
        return now?.also { if (side != 0 || it.isStart) mySide = it.mySide }
    }

    override fun think(asked: Boolean) {
        val board = tracker.board ?: return host.rest()
        val version = version
        val left = host.grabSharp(header)?.let { ChessDetector.clock(it, it.width, isRight, lower) }
        val best = brain.advise(board, ChessBrain.millis(left)) ?: return host.rest()
        Log.d(TAG, "chess: $board, clock $left, ${Chess.text(best.move)} ${best.score} at depth ${best.depth}${if (best.isStrong) "" else ", without Stockfish"}")
        host.present(this, needsTurn = false, isStill(version)) { show(board.replayed(), best, version) }
    }

    private fun show(board: ChessBoard, a: ChessAdvice, version: Int) {
        val grid = grid ?: return host.reset()
        shown = board
        advice = a
        val (title, detail) = describe(board, a)
        show(grid, listOf(cell(Chess.from(a.move)), cell(Chess.to(a.move))), version, SystemClock.uptimeMillis()) { from, to, _ ->
            OverlayContent(
                title = title, subtitle = detail, textY = textY(grid) * host.scale,
                good = a.mateIn > 0 || a.gain > 0 || a.score >= WINNING,
                pieces = pieces(board, a.move),
                pick = PickDrawing(
                    from, to, grid.pitch * 0.12f * host.scale,
                    known = if (host.debug) (0 until 64).filter { board[it] != 0 }.map { PickDrawing.Known(place(grid, cell(it)), letter(board[it])) } else emptyList(),
                    onBoard = true
                ),
                notes = if (host.debug) listOf(host.timing, "${Chess.text(a.move)}, ${a.score}, profondeur ${a.depth}", board.fen()) else emptyList()
            )
        }
        brain.expect(board.replayed().also { it.play(a.move) })
    }

    /** Where a square is, row by row from the top left. */
    private fun cell(square: Int) =
        if (mySide >= 0) (7 - Chess.rank(square)) * 8 + Chess.file(square) else Chess.rank(square) * 8 + 7 - Chess.file(square)

    private fun letter(piece: Int) = "PCFTDR"[abs(piece) - 1].toString().let { if (piece > 0) it else it.lowercase() }

    /** The one to move, then the one to choose or to take. */
    private fun pieces(board: ChessBoard, move: Int): Pair<Int, Int> {
        val promotion = Chess.promotion(move) * if (board.side == Chess.WHITE) 1 else -1
        return board[Chess.from(move)] to if (promotion != 0) promotion else board.taken(move)
    }

    private fun describe(board: ChessBoard, a: ChessAdvice): Pair<String, String> {
        val from = Chess.from(a.move)
        val to = Chess.name(Chess.to(a.move))
        val piece = NAMES[abs(board[from])]
        val promotion = Chess.promotion(a.move)
        val taken = abs(board.taken(a.move))
        val isCastling = board.isCastling(a.move)
        val isCheck = board.replayed().also { it.play(a.move) }.isCheck
        val title = when {
            isCastling -> if (Chess.to(a.move) > from) "Petit roque" else "Grand roque"
            promotion != 0 -> "Pion en $to"
            taken != 0 -> "$piece prend ${CHOICES[taken]}"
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
                a.gain > 0 && a.score > -EVEN && (a.gain > 1 || a.score >= 2 * EVEN || taken != 0) -> when {
                    taken != 0 && promotion == 0 -> if (a.gain >= Chess.WORTH[taken]) "Prise gratuite" else "Bon échange"
                    a.prize != 0 -> "Pour prendre ${THEIRS[a.prize]}"
                    else -> "Tu gagnes une dame"
                }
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

    override fun close() = brain.close()

    private companion object {
        const val TAG = "PlatoHelper"
        /** More squares than what moves can cover. */
        const val ODD = 5
        const val ODD_MS = 200L
        const val TRY_MS = 1000L
        /** In hundredths of a pawn. */
        const val EVEN = 80
        const val WINNING = 400
        val NAMES = listOf("", "Pion", "Cavalier", "Fou", "Tour", "Dame", "Roi")
        val CHOICES = listOf("", "le pion", "le cavalier", "le fou", "la tour", "la dame")
        val THEIRS = listOf("", "un pion", "son cavalier", "son fou", "sa tour", "sa dame")
    }
}
