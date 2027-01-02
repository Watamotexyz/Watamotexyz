package com.watamote.plato.core

/**
 * Follows a game of dominoes from picture to picture, always when it is my turn: what the other
 * player had to draw tells what they lack, and the points tell which way of playing this is.
 * @param isFives whether the last game was "all fives"
 */
class DominoTracker(isFives: Boolean) {
    var isFives = isFives
        private set
    private var doubts = 0
    private var last: DominoState? = null
    /** The first double that was played, as far as we know. */
    var spinner: Int? = null
        private set

    /** @return null when the game does not let me play what it should */
    fun update(s: DominoSight): DominoState? {
        val before = last?.takeIf {
            // In the same round, tiles only go from a hand to the line.
            it.played and s.line.mask.inv() == 0 && it.hand and (s.mask or s.line.mask).inv() == 0 && s.boneyard <= it.boneyard &&
                it.goal == (s.scores?.get(2) ?: it.goal)
        }
        if (before == null) spinner = null
        val added = s.line.mask and (before?.played ?: 0).inv()
        findSpinner(s.line, added, before)

        val scores = s.scores ?: last?.run { listOf(score, theirScore, goal) } ?: listOf(0, 0, 50)
        val steps = before?.let { steps(it, added, s) }
        learnMode(s, before, steps, scores)
        val chain = chain(s.line)
        if (!s.line.tiles.isEmpty() && chain.playable(isFives) and s.mask != s.bright) return null
        val now = DominoState(
            s.mask, s.line.mask, chain, s.theirs, s.boneyard, scores[0], scores[1], scores[2], isFives, before?.let { lacks(it, added, s, steps) }.orEmpty()
        )
        last = now
        return now
    }

    /** The first double of the line. */
    private fun findSpinner(line: DominoLine, added: Int, before: DominoState?) {
        line.spinner?.let { spinner = it }
        if (spinner != null) return
        val doubles = Domino.tiles(added).filter(Domino::isDouble)
        // I played before them.
        if (before != null) spinner = doubles.firstOrNull { before.hand shr it and 1 != 0 } ?: doubles.singleOrNull()
    }

    private fun chain(line: DominoLine) = DominoChain.of(line, spinner)

    /** What happened since the last picture, when that is clear: each way to get there. */
    private class Step(val mine: DominoChain?, val afterMe: DominoChain, val theirs: DominoChain?)

    private fun steps(before: DominoState, added: Int, s: DominoSight): List<Step> {
        val mine = Domino.tiles(added and before.hand)
        val theirs = Domino.tiles(added and before.hand.inv())
        if (mine.size > 1 || theirs.size > 1) return emptyList()
        fun after(chain: DominoChain, tile: Int?): List<DominoChain?> =
            if (tile == null) listOf(null) else if (chain.isEmpty) listOf(chain.play(tile, 0))
            else (0..3).filter { end -> chain.at(end, true).let { it != DominoChain.NONE && (Domino.low(tile) == it || Domino.high(tile) == it) } }.map { chain.play(tile, it) }
        val now = chain(s.line).normal
        return after(before.chain, mine.firstOrNull()).flatMap { a ->
            val middle = a ?: before.chain
            after(middle, theirs.firstOrNull()).map { b -> Step(a, middle, b) }
        }.filter { (it.theirs ?: it.afterMe).normal == now }
    }

    private fun learnMode(s: DominoSight, before: DominoState?, steps: List<Step>?, scores: List<Int>) {
        if (s.line.isCross) {
            learnFives()
            return
        }
        // Without anything to draw from the start, it is the other one.
        if (s.boneyard == 0 && s.hand.size + s.line.tiles.size + s.theirs < Domino.TILES) {
            isFives = false
            return
        }
        // Tiles that only go on the sides of the spinner.
        val chain = chain(s.line)
        if (!chain.isEmpty) {
            val line = chain.playable(false) and s.mask
            val more = chain.playable(true) and s.mask
            if (line != more && s.bright == line) isFives = false
            if (line != more && s.bright == more) learnFives()
        }
        if (s.scores == null) return
        fun points(c: DominoChain?) = c?.sum?.takeIf { it % 5 == 0 } ?: 0
        if (before == null) {
            // They opened the game with something that brings points.
            if (s.line.tiles.size == 1 && points(chain) > 0 && scores[0] == 0) when (scores[1]) {
                0 -> doubt()
                points(chain) -> learnFives()
            }
            return
        }
        val gained = listOf(scores[0] - before.score, scores[1] - before.theirScore)
        if (gained.any { it != 0 }) {
            // In the other ways to play, a round only gives points when it is over.
            if (gained.all { it >= 0 && it % 5 == 0 }) learnFives()
        } else if (!steps.isNullOrEmpty()) when {
            // Mine had plenty of time to show.
            steps.all { points(it.mine) > 0 } -> isFives = false
            steps.all { points(it.mine) + points(it.theirs) > 0 } -> doubt()
        }
    }

    private fun learnFives() {
        isFives = true
        doubts = 0
    }

    /** Points were due, and nobody got them: twice, in case they only showed a bit later. */
    private fun doubt() {
        if (++doubts < 2) return
        isFives = false
        doubts = 0
    }

    /** What is known of the tiles of the other player. */
    private fun lacks(before: DominoState, added: Int, s: DominoSight, steps: List<Step>?): List<DominoLack> {
        val played = Domino.tiles(added and before.hand.inv())
        // The tile that they played may be one of those. What came from the wrong way to play tells nothing.
        val lacks = before.lacks.filter { isFives || !before.isFives }.map { l -> DominoLack(l.values, l.count - played.count { l.allowed shr it and 1 != 0 }) }.toMutableList()
        if (!steps.isNullOrEmpty()) {
            val mine = added and before.hand
            val drawnByMe = Integer.bitCount(s.mask) - Integer.bitCount(before.hand) + Integer.bitCount(mine)
            val drawn = before.boneyard - s.boneyard - drawnByMe
            val hasPassed = played.isEmpty() && mine != 0 && s.boneyard == 0
            // They drew until they could play: all the other tiles are of no use there.
            if (drawn > 0 && played.size == 1 || hasPassed) {
                val values = steps.map { step -> (0..3).map { step.afterMe.at(it, isFives) }.filter { it != DominoChain.NONE }.toSet() }.reduce { a, b -> a intersect b }
                if (values.isNotEmpty()) lacks.add(DominoLack(values, s.theirs))
            }
        }
        return lacks.map { DominoLack(it.values, minOf(it.count, s.theirs)) }.filter { it.count > 0 }
    }
}
