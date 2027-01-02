package com.watamote.plato.core

import java.util.concurrent.ConcurrentHashMap

/** Thrown when there is no time left. */
class OutOfTime : RuntimeException(null, null, false, false)

/**
 * How long something may take.
 * @param deadline as in [System.nanoTime]
 * @param whole what this is a part of: it ends with it at the latest
 */
class Budget private constructor(private val deadline: Long, private val whole: Budget?) {
    @Volatile private var isStopped = false

    val isOver: Boolean
        get() = isStopped || System.nanoTime() - deadline > 0 || whole?.isOver ?: Thread.currentThread().isInterrupted

    /** In milliseconds. */
    val left get() = ((deadline - System.nanoTime()) / 1_000_000).coerceAtLeast(0)

    /** From any thread, when the result is not needed any more. */
    fun stop() {
        isStopped = true
    }

    fun check() {
        if (isOver) throw OutOfTime()
    }

    fun part(millis: Long) = Budget(System.nanoTime() + millis * 1_000_000, this)

    companion object {
        fun ofMillis(millis: Long) = Budget(System.nanoTime() + millis * 1_000_000, null)
    }
}

/**
 * Answers worked out before they are needed, while the other player thinks.
 * @param start runs something on another thread, which must not slow down the game
 */
class Ahead<Board : Any, Answer : Any>(private val start: (() -> Unit) -> Unit) {
    private val answers = ConcurrentHashMap<Board, Answer>()
    @Volatile private var budget: Budget? = null

    /** The answer for this board, if there was enough time to prepare it. */
    operator fun get(board: Board): Answer? = answers[board]

    /**
     * Forgets the boards that were expected so far, and works on these ones.
     * @param think each one takes more time than the previous one, and gives better answers
     */
    fun expect(boards: () -> List<Board>, vararg think: (Board, Budget) -> Answer?) = prepare(LONGEST_MS) { mine ->
        val list = boards()
        for (pass in think) for (board in list) work(board, mine, pass)
    }

    /**
     * Forgets the boards that were expected so far, and does this instead.
     * @param task calls [work] for each board, the most likely ones first; it may throw [OutOfTime]
     */
    fun prepare(millis: Long, task: Ahead<Board, Answer>.(Budget) -> Unit) {
        stop()
        answers.clear()
        val mine = Budget.ofMillis(millis).also { budget = it }
        start {
            try {
                mine.check()
                task(mine)
            } catch (e: OutOfTime) {
                // there is something else to do
            }
        }
    }

    /** Keeps the answer for this board, unless it comes too late. */
    fun work(board: Board, budget: Budget, think: (Board, Budget) -> Answer?) {
        val answer = think(board, budget)
        budget.check()
        if (answer != null) answers[board] = answer
    }

    fun stop() {
        budget?.stop()
    }

    private companion object {
        /** The other player may have left. */
        const val LONGEST_MS = 40_000L
    }
}
