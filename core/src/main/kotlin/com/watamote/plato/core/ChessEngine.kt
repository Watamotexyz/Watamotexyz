package com.watamote.plato.core

import java.io.BufferedReader
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A chess program that runs beside us, such as Stockfish: we write to it and read its answers, in
 * the usual language of such programs (UCI). Used from one thread at a time.
 * @param command how to start it
 */
class ChessEngine(private val command: List<String>, private val threads: Int, private val memoryMb: Int = 32) {
    private val lock = Object()
    @Volatile private var process: Process? = null
    /** What it said about the current search. */
    private var line: ChessLine? = null
    private var isSearching = false
    /** How many depths in a row ended with the same first move. */
    private var steady = 0
    /** The best moves, when more than one is asked for, and how many it looks for now. */
    private var best = emptyArray<Int?>()
    private var lines = 1
    private var isReady = false
    private var starts = 0

    /** Whether there is still hope that it answers. */
    val isUsable get() = isRunning || starts < MOST_STARTS

    private val isRunning get() = process?.isAlive == true

    /** Takes a moment the first time; nothing to do when it is running already. */
    @Synchronized
    fun start(): Boolean {
        if (isRunning && isReady) return true
        close()
        if (starts >= MOST_STARTS) return false
        starts++
        try {
            val it = ProcessBuilder(command).redirectErrorStream(true).start()
            process = it
            val reader = it.inputStream.bufferedReader()
            Thread({ listen(it, reader) }, "chess").apply { isDaemon = true }.start()
        } catch (e: IOException) {
            return false
        }
        lines = 1
        send("uci")
        send("setoption name Threads value $threads")
        send("setoption name Hash value $memoryMb")
        send("isready")
        return waitUntil(START_MS) { isReady }.also { if (!it) close() }
    }

    private fun listen(from: Process, reader: BufferedReader) {
        try {
            while (true) {
                val words = (reader.readLine() ?: break).split(' ')
                synchronized(lock) {
                    if (process != from) return
                    when (words[0]) {
                        "readyok" -> isReady = true
                        "info" -> read(words)
                        "bestmove" -> {
                            isSearching = false
                            val best = Chess.parse(words.getOrNull(1).orEmpty())
                            val known = line
                            if (best != null && known?.moves?.firstOrNull() != best) {
                                line = ChessLine(listOfNotNull(best, Chess.parse(words.getOrNull(3).orEmpty())), known?.score ?: 0, known?.mateIn ?: 0, known?.depth ?: 0)
                            }
                        }
                    }
                    lock.notifyAll()
                }
            }
        } catch (e: IOException) {
            // it was stopped
        }
        synchronized(lock) {
            if (process == from) {
                isSearching = false
                isReady = false
                lock.notifyAll()
            }
        }
    }

    /** "info depth 12 ... score cp 35 ... pv e2e4 e7e5" */
    private fun read(words: List<String>) {
        fun after(name: String) = words.indexOf(name).let { if (it < 0) null else words.getOrNull(it + 1) }
        val at = words.indexOf("pv")
        val moves = if (at < 0) return else words.drop(at + 1).mapNotNull { Chess.parse(it) }
        val rank = after("multipv")?.toIntOrNull() ?: 1
        if (moves.isNotEmpty() && rank <= best.size) best[rank - 1] = moves[0]
        if (rank > 1) return
        val score = words.indexOf("score")
        // What is only a limit does not tell much.
        if (moves.isEmpty() || score < 0 || "upperbound" in words || "lowerbound" in words) return
        val number = words.getOrNull(score + 2)?.toIntOrNull() ?: return
        val isMate = words[score + 1] == "mate"
        val depth = after("depth")?.toIntOrNull() ?: 0
        steady = if (line?.moves?.firstOrNull() != moves[0]) 0 else if (depth > line!!.depth) steady + 1 else steady
        // At the end it sometimes only repeats the beginning of what it found before.
        val before = line?.moves.orEmpty()
        val whole = if (before.size > moves.size && before.subList(0, moves.size) == moves) before else moves
        line = ChessLine(whole, if (isMate) (if (number > 0) 30_000 else -30_000) else number, if (isMate) number else 0, depth)
    }

    private fun send(text: String) {
        try {
            process?.outputStream?.apply {
                write((text + "\n").toByteArray())
                flush()
            }
        } catch (e: IOException) {
            // [listen] will see that it is gone
        }
    }

    /** Makes whoever waits for it look at once whether that is still needed. */
    fun wake() = synchronized(lock) { lock.notifyAll() }

    private fun waitUntil(millis: Long, what: () -> Boolean): Boolean {
        val end = System.nanoTime() + millis * 1_000_000
        synchronized(lock) {
            while (!what()) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0 || !isRunning) return what()
                lock.wait(minOf(left, 20))
            }
        }
        return true
    }

    /** Ends the current search, if there is one. */
    @Synchronized
    fun stop() {
        if (!synchronized(lock) { isSearching }) return
        send("stop")
        if (!waitUntil(STOP_MS) { !isSearching }) close()
    }

    private fun go(board: ChessBoard, millis: Long, count: Int = 1, among: List<Int> = emptyList()) {
        if (count != lines) send("setoption name MultiPV value $count")
        lines = count
        synchronized(lock) {
            line = null
            steady = 0
            best = arrayOfNulls(count)
            isSearching = true
        }
        // With the moves, it knows which positions were there already.
        val moves = board.moves()
        send("position fen ${board.origin}" + if (moves.isEmpty()) "" else moves.joinToString(" ", " moves ") { Chess.text(it) })
        send("go movetime $millis" + if (among.isEmpty()) "" else among.joinToString(" ", " searchmoves ") { Chess.text(it) })
    }

    /** Thinks about this board until [stop], without waiting for the answer. What it finds helps later. */
    @Synchronized
    fun prepare(board: ChessBoard, millis: Long) {
        stop()
        if (start()) go(board, millis)
    }

    /**
     * @param budget may end it earlier
     * @param among the only moves to choose from, if not all of them
     * @return null when the program does not work here
     */
    @Synchronized
    fun think(board: ChessBoard, millis: Long, budget: Budget? = null, among: List<Int> = emptyList()): ChessLine? {
        stop()
        if (!start()) return null
        go(board, millis, among = among)
        val begin = System.nanoTime()
        // No need to go on when it keeps on finding the same.
        finish(millis, budget) {
            val now = line
            now != null && (now.mateIn > 0 && now.mateIn <= 10 && now.depth >= 2 * now.mateIn + 2 ||
                steady >= STEADY && now.depth >= DEEP && System.nanoTime() - begin > millis * 300_000)
        }
        return synchronized(lock) { line }?.takeIf { it.moves.isNotEmpty() }?.also { starts = 1 }
    }

    /** The best moves for whoever plays now, the best one first. */
    @Synchronized
    fun choices(board: ChessBoard, millis: Long, count: Int, budget: Budget): List<Int> {
        stop()
        if (!start()) return emptyList()
        go(board, millis, count)
        finish(millis, budget) { false }
        return synchronized(lock) { best.filterNotNull() }.distinct()
    }

    private fun finish(millis: Long, budget: Budget?, isEnough: () -> Boolean) {
        waitUntil(millis + STOP_MS) { !isSearching || budget?.isOver == true || isEnough() }
        if (synchronized(lock) { !isSearching }) return
        send("stop")
        if (!waitUntil(STOP_MS) { !isSearching }) close()
    }

    /** Ends the program. It starts again when it is needed. */
    @Synchronized
    fun close() {
        val old = process ?: return
        synchronized(lock) {
            process = null
            isReady = false
            isSearching = false
        }
        try {
            old.outputStream.apply {
                write("quit\n".toByteArray())
                close()
            }
        } catch (e: IOException) {
            // it is gone already
        }
        if (!old.waitFor(200, TimeUnit.MILLISECONDS)) old.destroy()
    }

    private companion object {
        const val MOST_STARTS = 3
        const val START_MS = 4000L
        const val STOP_MS = 1000L
        const val STEADY = 3
        const val DEEP = 12
    }
}
