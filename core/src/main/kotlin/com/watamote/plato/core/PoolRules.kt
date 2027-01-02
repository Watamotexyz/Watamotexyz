package com.watamote.plato.core

/** The games that Plato has on this table. Balls are bits: 1 shl their number. */
enum class PoolMode { EIGHT, NINE, CUTTHROAT, TRICK }

/**
 * What the player who shoots may do.
 * @param mine the balls of this player, 0 for both while the table is open
 */
data class PoolRules(val mode: PoolMode, val mine: Int = 0, val theirs: Int = 0) {
    enum class End { WON, LOST, AGAIN, PASS }

    /** @param inHand the other player places the cue ball; [rules] are for the one who shoots next */
    class Verdict(val end: End, val inHand: Boolean, val rules: PoolRules)

    val isOpen get() = mine == 0 && mode != PoolMode.NINE

    fun swapped() = PoolRules(mode, theirs, mine)

    /** The balls that may be touched first. */
    fun targets(present: Int): Int {
        val balls = present and CUE.inv()
        return when (mode) {
            PoolMode.NINE -> Integer.lowestOneBit(balls)
            PoolMode.CUTTHROAT -> balls and mine.inv()
            else -> (if (isOpen) balls and EIGHT.inv() else balls and mine).takeIf { it != 0 } ?: (balls and EIGHT)
        }
    }

    /** The balls that bring something in a pocket. */
    fun wanted(present: Int) = if (mode == PoolMode.NINE) present and CUE.inv() else targets(present)

    /**
     * What a shot leads to.
     * @param present the balls before it
     */
    fun judge(shot: PoolShot, present: Int, breaking: Boolean = false): Verdict {
        var potted = 0
        for (i in 0 until shot.pots) potted = potted or (1 shl shot.potted[i])
        val fair = !shot.scratch && shot.first > 0 && (breaking || targets(present) shr shot.first and 1 != 0)
        val foul = Verdict(End.PASS, true, swapped())
        if (mode == PoolMode.NINE) return when {
            !fair -> foul
            potted and NINE != 0 -> Verdict(End.WON, false, this)
            potted != 0 -> Verdict(End.AGAIN, false, this)
            else -> Verdict(End.PASS, false, this)
        }
        if (mode == PoolMode.CUTTHROAT) return when {
            shot.balls.present and mine == 0 -> Verdict(End.LOST, false, this)
            !fair -> foul
            targets(shot.balls.present) == 0 -> Verdict(End.WON, false, this)
            potted and mine.inv() != 0 -> Verdict(End.AGAIN, false, this)
            else -> Verdict(End.PASS, false, swapped())
        }
        if (potted and EIGHT != 0 && !breaking) {
            return Verdict(if (fair && targets(present) == EIGHT) End.WON else End.LOST, false, this)
        }
        if (!fair) return foul
        var next = this
        if (isOpen && !breaking && potted != 0) {
            val kind = if (shot.potted[0] < 8) SOLIDS else STRIPES
            next = PoolRules(mode, kind, BALLS and kind.inv())
        }
        val scored = potted != 0 && (breaking || potted and next.mine != 0)
        if (!scored || mode == PoolMode.TRICK && !breaking && points(shot, next.mine) == 0) return Verdict(End.PASS, false, next.swapped())
        return Verdict(End.AGAIN, false, next)
    }

    companion object {
        const val CUE = 1
        const val EIGHT = 1 shl 8
        const val NINE = 1 shl 9
        const val SOLIDS = 0xFE
        const val STRIPES = 0xFE00
        const val BALLS = SOLIDS or STRIPES

        /** What makes a shot a special one, in the order of their points. */
        fun isCombo(shot: PoolShot, ball: Int) = shot.touched[ball] and CUE == 0 && shot.touched[ball] != 0
        fun isBank(shot: PoolShot, ball: Int) = shot.cushions[ball] > 0
        fun isKick(shot: PoolShot, ball: Int) = shot.kicks > 0 && shot.first == ball
        fun isKiss(shot: PoolShot, ball: Int) = shot.touched[ball] and CUE != 0 && shot.first != ball

        /** The points of a shot in the game of trick shots; 0 for an ordinary one. */
        fun points(shot: PoolShot, mine: Int): Int {
            var sum = 0
            for (i in 0 until shot.pots) {
                val ball = shot.potted[i]
                if (ball == 0) continue
                if (mine shr ball and 1 == 0 && ball != 8) sum -= 10
                else {
                    if (isCombo(shot, ball)) sum += 20
                    if (isBank(shot, ball)) sum += 30
                    if (isKick(shot, ball)) sum += 40
                    if (isKiss(shot, ball)) sum += 50
                }
            }
            return sum
        }
    }
}
