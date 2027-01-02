package com.watamote.plato.core

/**
 * Plays "4 in a row" without making anyone wait: while the other player thinks, it prepares the
 * answer to everything they can do.
 * @param start see [Ahead]
 */
class FourBrain(start: (() -> Unit) -> Unit) {
    private val proof = FourProof()
    private val live = FourSolver(150, proof)
    private val quick = FourSolver(100, proof, isAlone = true)
    private val deep = FourSolver(2000, proof, isAlone = true)
    private val next = Ahead<FourBoard, FourAdvice>(start)
    private var expected: FourBoard? = null
    private var last: Pair<FourBoard, FourAdvice>? = null

    /** @param budgetMs rarely needed: only to be sure of the result, whatever the phone */
    fun advise(board: FourBoard, budgetMs: Long): FourAdvice? {
        val known = last?.takeIf { it.first == board }?.second ?: opening(board) ?: next[board]
        if (known == null) next.stop()
        return (known ?: live.advise(board.mine, board.theirs, Budget.ofMillis(budgetMs)))?.also { last = board to it }
    }

    /** The player is about to follow this advice, then it will be the turn of the other one. */
    fun expect(board: FourBoard, advice: FourAdvice) {
        if (board == expected) return
        expected = board
        val mine = board.mine or FourSolver.bit(advice.column, advice.row)
        fun think(solver: FourSolver) = { b: FourBoard, budget: Budget -> solver.advise(b.mine, b.theirs, budget) }
        next.expect({
            if (FourSolver.hasFour(mine)) emptyList() else {
                val cells = FourSolver.possible(mine or board.theirs)
                FourSolver.CENTER_FIRST.map { cells and FourSolver.columnMask(it) }.filter { it != 0L }
                    .map { FourBoard(mine, board.theirs or it) }
            }
        }, think(quick), think(deep))
    }

    /** Before the first game: nothing is slower than what was never done. */
    fun warmUp() = FourBoard(0, 0).let { expect(it, opening(it)!!) }

    /** The best first piece, worked out once and for all. */
    private fun opening(board: FourBoard): FourAdvice? {
        fun advice(column: Int, outlook: Outlook) = FourAdvice(
            column, java.lang.Long.numberOfTrailingZeros(FourSolver.possible(board.theirs) and FourSolver.columnMask(column)) % 7,
            outlook, 0, blocks = false, avoid = emptyList(), nodes = 0
        )
        if (board.mine != 0L) return null
        return when (java.lang.Long.numberOfTrailingZeros(board.theirs).takeIf { java.lang.Long.bitCount(board.theirs) <= 1 }) {
            64 -> advice(3, Outlook.WIN)
            0 * 7, 6 * 7 -> advice(3, Outlook.WIN)
            1 * 7 -> advice(2, Outlook.WIN)
            5 * 7 -> advice(4, Outlook.WIN)
            2 * 7 -> advice(4, Outlook.DRAW)
            4 * 7 -> advice(2, Outlook.DRAW)
            3 * 7 -> advice(3, Outlook.LOSS)
            else -> null
        }
    }
}

/** The same for dots and boxes. */
class BoxBrain(val layout: BoxLayout, start: (() -> Unit) -> Unit) {
    private val solver = BoxSolver(layout)
    private val next = Ahead<BoxBoard, BoxAdvice>(start)
    private var expected: BoxBoard? = null
    private var last: Pair<BoxBoard, BoxAdvice>? = null

    fun advise(board: BoxBoard, budgetMs: Long): BoxAdvice? {
        // Once given, an advice does not change.
        val known = last?.takeIf { it.first.drawn == board.drawn }?.second ?: next[board]
        if (known == null) next.stop()
        return (known ?: solver.advise(lines(board), board.lead, Budget.ofMillis(budgetMs)))?.also { last = board to it }
    }

    /** The player is about to follow this advice. */
    fun expect(board: BoxBoard, advice: BoxAdvice) {
        if (board == expected) return
        expected = board
        next.expect({ after(board, advice) }, { b, budget ->
            solver.advise(lines(b), b.lead, budget.part(300), compareMs = 80, isAlone = true)
        }, { b, budget ->
            solver.advise(lines(b), b.lead, budget.part(3000), compareMs = 400, isAlone = true)
        })
    }

    fun warmUp() {
        val empty = BoxBoard(emptySet(), 0)
        expect(empty, BoxAdvice(0, BoxMove.SAFE, 0, BoxOutlook.UNKNOWN))
    }

    private fun lines(board: BoxBoard) = BooleanArray(layout.lines) { it in board.drawn }

    /** The boards that I may find at my next turn, the most likely first. */
    private fun after(board: BoxBoard, advice: BoxAdvice): List<BoxBoard> {
        val position = Position(layout, lines(board))
        val closed = position.draw(advice.line)
        fun now(lead: Int) = BoxBoard(position.drawn().let { drawn -> drawn.indices.filterTo(HashSet()) { drawn[it] } }, lead)
        if (position.left == 0) return emptyList()
        if (closed > 0) return listOf(now(board.lead + closed))

        // They take what there is to take, then draw one more line.
        val lead = board.lead - position.takeAll()
        val moves = position.free.indices.filter { position.free[it] }
        val mark = position.mark
        val given = moves.associateWith { line -> position.give(line).also { position.undo(mark) } }
        return moves.sortedBy { given.getValue(it) }.map { line ->
            position.draw(line)
            now(lead).also { position.undo(mark) }
        }
    }
}
