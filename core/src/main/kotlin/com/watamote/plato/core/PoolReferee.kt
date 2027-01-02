package com.watamote.plato.core

import kotlin.math.hypot

/**
 * Remembers what the table alone does not tell: which game it is, whether it is the break, and which
 * balls are mine. Plato gives them with the first ball pocketed after the break.
 */
class PoolReferee {
    var rules = PoolRules(PoolMode.EIGHT)
        private set
    var isBreak = false
        private set
    /** The first balls were pocketed before we could look: only the player knows. */
    var needsGroup = false
        private set

    private var last: PoolBalls? = null
    /** The pocketed balls that gave the groups. */
    private var proof = 0
    private var wasBreak = false

    /** My turn starts, or goes on: these are the balls. */
    fun onMyTurn(balls: PoolBalls) {
        val before = last
        val added = if (before == null) 15 else Integer.bitCount(balls.present and before.present.inv() and OTHERS)
        // One more is not another game: it was put back after a foul, or misread before.
        if (before == null || added > 2 || isRack(balls) && !isBreak) start(balls)
        else if (balls.present and proof != 0) {
            // That ball is still there: it was hidden by something.
            rules = PoolRules(rules.mode)
            proof = 0
        } else if (added == 0) gone(before.present and balls.present.inv() and OTHERS, mine = false, first = 0)
        // Until something moves, the other player may also have left the break to me.
        isBreak = isRack(balls)
        last = balls
    }

    /**
     * My shot is over.
     * @param first the ball that was meant to go into a pocket, or 0
     */
    fun onMyShot(balls: PoolBalls, first: Int) {
        val before = last ?: return
        gone(before.present and balls.present.inv() and OTHERS, mine = true, first, scratch = 0 !in balls)
        last = balls
    }

    /** The player shows one of their balls; the 8 when nobody has any yet. */
    fun onPointed(ball: Int) {
        needsGroup = false
        proof = 0
        if (rules.mode != PoolMode.EIGHT) return
        if (ball == 8) rules = PoolRules(PoolMode.EIGHT) else give(ball < 8)
    }

    private fun start(balls: PoolBalls) {
        val count = Integer.bitCount(balls.present and OTHERS)
        val isNine = balls.present and OTHERS and NINE_BALLS.inv() == 0 && 9 in balls && 8 in balls
        rules = PoolRules(if (isNine) PoolMode.NINE else PoolMode.EIGHT)
        // With all of them there, nobody has any group yet.
        needsGroup = !isNine && count < 15 && rules.targets(balls.present) != PoolRules.EIGHT
        wasBreak = isRack(balls)
        proof = 0
    }

    /** What happened to the balls [gone] in the last shots of a player. */
    private fun gone(gone: Int, mine: Boolean, first: Int, scratch: Boolean = false) {
        val onBreak = wasBreak
        if (isBreak || onBreak) wasBreak = false
        val kinds = gone and PoolRules.BALLS
        if (kinds == 0 || onBreak || scratch || !rules.isOpen || rules.mode != PoolMode.EIGHT) return
        val solids = kinds and PoolRules.SOLIDS
        val stripes = kinds and PoolRules.STRIPES
        when {
            stripes == 0 -> give(mine)
            solids == 0 -> give(!mine)
            first != 0 && kinds shr first and 1 != 0 -> give((first < 8) == mine)
            else -> needsGroup = true
        }
        if (!rules.isOpen) {
            needsGroup = false
            proof = kinds
        }
    }

    private fun give(solids: Boolean) {
        rules = if (solids) PoolRules(rules.mode, PoolRules.SOLIDS, PoolRules.STRIPES) else PoolRules(rules.mode, PoolRules.STRIPES, PoolRules.SOLIDS)
    }

    companion object {
        private const val OTHERS = 0xFFFE
        private const val NINE_BALLS = 0x3FE

        /** Whether nobody has played yet: all the balls lie in a tight group at the other end. */
        fun isRack(balls: PoolBalls): Boolean {
            val all = (1 until PoolTable.BALLS).filter { it in balls }
            if (all.size != 15 && all.size != 9) return false
            return all.all { a -> all.count { b -> a != b && hypot(balls.x[a] - balls.x[b], balls.y[a] - balls.y[b]) < 2.3f * PoolTable.RADIUS } >= 2 }
        }
    }
}
