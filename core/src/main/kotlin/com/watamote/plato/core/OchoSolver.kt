package com.watamote.plato.core

import kotlin.math.sqrt

/** What the rules of Plato do not say, or null while nobody knows: then the calculation tries both. */
data class OchoRules(
    /** With two players, a reverse card makes the one who plays it play again. */
    val reverseSkips: Boolean? = null,
    /** A card that was just drawn can be played at once. */
    val playsDrawn: Boolean? = null
)

/**
 * A game where I have to play.
 * @param hand my cards
 * @param others what is known of the cards of each other player, in the order of the clock
 * @param color to follow: its bit, or those of several ones when it is not known
 * @param owed cards to draw unless I answer
 * @param gone how many of each card are in the pile, the one on top included
 */
class OchoState(
    val hand: List<Int>, val others: List<OchoHidden>, val top: Int, val color: Int, val isClockwise: Boolean = true,
    val owed: Int = 0, val gone: IntArray = IntArray(Ocho.CARDS), val withSpecial: Boolean = false
)

/**
 * The cards of another player.
 * @param not for each card, those that it cannot be, one bit for each
 */
class OchoHidden(val not: LongArray) {
    constructor(cards: Int) : this(LongArray(cards))

    val cards get() = not.size
}

/**
 * @param card to play, or [DRAW]
 * @param color to ask for, or -1
 */
data class OchoAction(val card: Int, val color: Int = -1) {
    companion object {
        const val DRAW = -1
    }
}

/** @param chance to win the game after that, from 0 to 1 */
class OchoChoice(val action: OchoAction, val chance: Float, val doubt: Float)

/**
 * How a player chooses a card, when there is no time to think.
 * Found by playing many games against itself.
 */
class OchoHabits(
    /** For each other card of the same color: those that are alone in theirs are harder to get rid of. */
    val sameColor: Float = -0.4f,
    /** For a card with the same number in another color, which is another way to follow. */
    val sameKind: Float = -1f,
    /** Jokers are kept for the end. */
    val eight: Float = -6f, val plus4: Float = -12f, val shield: Float = -6f, val xray: Float = -4f,
    val skip: Float = 0.5f, val reverse: Float = 0.5f, val plus2: Float = -0.8f, val skull: Float = 1f, val ghost: Float = 0.5f,
    /** More for those that stop the next player, when they have few cards left. */
    val threat: Float = 4.5f,
    /** How much is left to luck. */
    val noise: Float = 0.3f
)

/** Compares what can be played by finishing the game thousands of times, with the same cards for each choice. */
class OchoSolver(private val rules: OchoRules = OchoRules(), private val habits: OchoHabits = OchoHabits()) {
    /** All that the player can do. @param playable my cards that the game lets me play */
    fun actions(state: OchoState, playable: List<Int>): List<OchoAction> {
        val hand = state.hand
        val cards = playable.distinct().flatMap { card ->
            if (!Ocho.isJoker(card)) listOf(OchoAction(card))
            else {
                val left = hand - card
                // To ask for a color that I do not have is only good to get rid of the last card.
                val colors = (0 until 4).filter { color -> left.any { Ocho.colorOf(it) == color } }.ifEmpty { listOf(0, 1, 2, 3) }
                colors.map { OchoAction(card, it) }
            }
        }
        return cards + OchoAction(OchoAction.DRAW)
    }

    /** The same as [compare], but playing comes before drawing when both are about as good. */
    fun best(state: OchoState, actions: List<OchoAction>, budget: Budget, threads: Int = 1): List<OchoChoice> {
        val all = compare(state, actions, budget, threads = threads)
        if (all[0].action.card != OchoAction.DRAW) return all
        val card = all.firstOrNull { it.action.card != OchoAction.DRAW } ?: return all
        return if (all[0].chance - card.chance < SMALL) listOf(card) + (all - card) else all
    }

    /**
     * @param games for each choice, when there is enough time
     * @return the best choice first
     */
    fun compare(state: OchoState, actions: List<OchoAction>, budget: Budget, games: Int = 40_000, threads: Int = 1, seed: Long = 1): List<OchoChoice> {
        val all = Score(actions.size)
        fun run(number: Int) {
            val table = OchoPlay(state.others.size + 1, habits)
            val mine = Score(actions.size)
            var game = number
            while (game < games && !all.isOver) {
                repeat(ROUND) {
                    var first = 0f
                    for (i in actions.indices) {
                        if (!all.isIn[i]) continue
                        table.deal(state, rules, seed * 1_000_003 + game)
                        table.start(actions[i])
                        val won = table.finish()
                        if (i == 0) first = won
                        mine.add(i, won, first)
                    }
                    game += threads
                }
                all.add(mine)
                if (budget.isOver) break
            }
        }
        val others = (1 until threads).map { number -> Thread { run(number) }.apply { priority = Thread.currentThread().priority; start() } }
        run(0)
        others.forEach { it.join() }
        return actions.indices.map { OchoChoice(actions[it], all.chance(it), all.doubt(it)) }.sortedByDescending { it.chance }
    }

    /** What the games say so far. */
    private class Score(size: Int) {
        private val wins = FloatArray(size)
        /** Squares of the differences with the first choice. */
        private val gaps = FloatArray(size)
        private val played = IntArray(size)
        /** Those that can still be the best one. */
        val isIn = BooleanArray(size) { true }
        @Volatile var isOver = size == 1
            private set

        fun chance(i: Int) = if (played[i] == 0) 0f else wins[i] / played[i]
        fun doubt(i: Int) = if (played[i] == 0) 1f else sqrt(gaps[i]) / played[i]

        fun add(i: Int, won: Float, first: Float) {
            wins[i] += won
            gaps[i] += (won - first) * (won - first)
            played[i]++
        }

        @Synchronized fun add(s: Score) {
            for (i in wins.indices) {
                wins[i] += s.wins[i]
                gaps[i] += s.gaps[i]
                played[i] += s.played[i]
                s.wins[i] = 0f
                s.gaps[i] = 0f
                s.played[i] = 0
            }
            if (played[0] < ENOUGH) return
            val best = wins.indices.filter { isIn[it] }.maxByOrNull { chance(it) }!!
            // The first one stays, to compare with.
            for (i in wins.indices) if (i != 0 && i != best && chance(best) - chance(i) > SURE * (doubt(i) + doubt(best))) isIn[i] = false
            if (wins.indices.none { it != 0 && it != best && isIn[it] } && (best == 0 || chance(best) - chance(0) > SURE * doubt(best))) isOver = true
        }
    }

    private companion object {
        const val ROUND = 64
        const val ENOUGH = 1000
        const val SURE = 4f
        /** To draw has to be that much better: this is only an estimate. */
        const val SMALL = 0.015f
    }
}

/** A table where games are played, as fast as possible. */
class OchoPlay(private val n: Int, private val habits: OchoHabits, private val theirs: OchoHabits = habits) {
    /** How many of each card each player has, and one bit for each card that they have. */
    private val counts = Array(n) { IntArray(Ocho.CARDS) }
    private val held = LongArray(n)
    val sizes = IntArray(n)
    private val colors = Array(n) { IntArray(4) }

    private val deck = IntArray(400)
    private var deckSize = 0
    private val pile = IntArray(400)
    private var pileSize = 0

    var top = 0; private set
    var color = 0; private set
    private var direction = 1
    var owed = 0; private set
    private var attacker = 0
    var turn = 0; private set
    private var reverseSkips = false
    private var playsDrawn = false
    var winner = -1; private set

    private var random = 1L

    private fun next(bound: Int): Int {
        random = random xor (random shl 13)
        random = random xor (random ushr 7)
        random = random xor (random shl 17)
        return ((random ushr 33) * bound ushr 31).toInt()
    }

    private fun clear(seed: Long) {
        random = (seed + 1) * -7046029254386353131L or 1
        repeat(3) { next(2) }
        for (p in 0 until n) {
            counts[p].fill(0)
            colors[p].fill(0)
            held[p] = 0
            sizes[p] = 0
        }
        deckSize = 0
        pileSize = 0
        winner = -1
        turn = 0
        direction = 1
        owed = 0
        attacker = n - 1
    }

    /** A new game, where everybody gets their cards. */
    fun deal(rules: OchoRules, withSpecial: Boolean, seed: Long, first: Int) {
        clear(seed)
        for (card in 0 until Ocho.CARDS) repeat(Ocho.copies(card, withSpecial)) { deck[deckSize++] = card }
        shuffle(deck, deckSize)
        learn(rules)
        for (p in 0 until n) repeat(Ocho.DEALT) { give(p, deck[--deckSize]) }
        do {
            top = deck[--deckSize]
            pile[pileSize++] = top
        } while (Ocho.kindOf(top) > Ocho.NINE)
        color = Ocho.colorOf(top)
        turn = first
    }

    private fun learn(rules: OchoRules) {
        reverseSkips = n == 2 && rules.reverseSkips ?: (next(2) == 0)
        playsDrawn = rules.playsDrawn ?: (next(2) == 0)
    }

    /** Gives everybody cards that they may have. */
    fun deal(state: OchoState, rules: OchoRules, seed: Long) {
        clear(seed)
        learn(rules)
        for (card in state.hand) give(0, card)
        for (card in 0 until Ocho.CARDS) {
            repeat(state.gone[card]) { pile[pileSize++] = card }
            repeat(Ocho.copies(card, state.withSpecial) - state.gone[card] - counts[0][card]) { deck[deckSize++] = card }
        }
        top = state.top
        if (pileSize == 0) pile[pileSize++] = top
        shuffle(deck, deckSize)
        // Those that we know something about come first.
        for (p in 1 until n) for (not in state.others[p - 1].not) if (not != 0L) take(p, not)
        for (p in 1 until n) for (not in state.others[p - 1].not) if (not == 0L) take(p, 0)
        color = Ocho.colorOf(top)
        if (color < 0 || state.color and (1 shl color) == 0) {
            val choices = state.color and 15
            var k = next(maxOf(1, choices.countOneBits()))
            color = (0 until 4).firstOrNull { choices shr it and 1 == 1 && k-- == 0 } ?: next(4)
        }
        direction = if (state.isClockwise) 1 else n - 1
        owed = state.owed
        attacker = (n - direction) % n
    }

    private fun take(p: Int, not: Long) {
        var i = deckSize - 1
        while (i >= 0 && not shr deck[i] and 1L != 0L) i--
        if (i < 0) i = deckSize - 1
        if (i < 0) return
        val card = deck[i]
        deck[i] = deck[--deckSize]
        give(p, card)
    }

    private fun shuffle(cards: IntArray, size: Int) {
        for (i in size - 1 downTo 1) {
            val j = next(i + 1)
            val c = cards[i]
            cards[i] = cards[j]
            cards[j] = c
        }
    }

    private fun give(p: Int, card: Int) {
        if (counts[p][card]++ == 0) held[p] = held[p] or (1L shl card)
        sizes[p]++
        val c = Ocho.colorOf(card)
        if (c >= 0) colors[p][c]++
    }

    private fun draw(p: Int, cards: Int): Int {
        var last = -1
        repeat(cards) {
            if (deckSize == 0) {
                // All but the one on top are shuffled again.
                for (i in 0 until pileSize - 1) deck[deckSize++] = pile[i]
                if (pileSize > 0) pile[0] = pile[pileSize - 1]
                pileSize = minOf(pileSize, 1)
                shuffle(deck, deckSize)
                if (deckSize == 0) return last
            }
            last = deck[--deckSize]
            give(p, last)
        }
        return last
    }

    private fun after(p: Int, steps: Int = 1) = (p + direction * steps) % n

    /** Plays what I want to compare. */
    fun start(action: OchoAction) {
        if (action.card == OchoAction.DRAW) pick(0) else play(0, action.card, action.color)
    }

    /** Draws instead of playing. */
    private fun pick(p: Int) {
        if (owed > 0) {
            draw(p, owed)
            owed = 0
        } else {
            val card = draw(p, 1)
            if (playsDrawn && card >= 0 && Ocho.playable(top, color, false) shr card and 1L != 0L && !(Ocho.isJoker(card) && sizes[p] > 3)) {
                return play(p, card, if (Ocho.isJoker(card)) bestColor(p, card) else -1)
            }
        }
        turn = after(p)
    }

    fun play(p: Int, card: Int, asked: Int) {
        if (--counts[p][card] == 0) held[p] = held[p] and (1L shl card).inv()
        sizes[p]--
        val own = Ocho.colorOf(card)
        if (own >= 0) colors[p][own]--
        top = card
        pile[pileSize++] = card
        color = if (own >= 0) own else asked
        if (sizes[p] == 0) {
            winner = p
            return
        }
        var steps = 1
        val plus = Ocho.plus(card)
        if (plus > 0) {
            owed += plus
            attacker = p
        } else when (if (card < Ocho.EIGHT) card % Ocho.KINDS else card) {
            Ocho.SKIP -> steps = 2
            Ocho.REVERSE -> if (n > 2) direction = n - direction else if (reverseSkips) steps = 2
            Ocho.SHIELD -> if (owed > 0) {
                draw(attacker, owed)
                owed = 0
            }
            Ocho.SKULL -> for (q in 0 until n) if (colors[q][0] == 0) draw(q, 2)
            Ocho.GHOST -> {
                var fewest = p
                for (k in 1 until n) after(p, k).let { q -> if (sizes[q] < sizes[fewest] || sizes[q] == sizes[fewest] && next(2) == 0) fewest = q }
                draw(fewest, 2)
            }
        }
        turn = after(p, steps)
    }

    private fun bestColor(p: Int, card: Int): Int {
        var best = 0
        var most = -1
        for (c in 0 until 4) {
            val count = colors[p][c] * 4 + next(4)
            if (count > most) {
                most = count
                best = c
            }
        }
        return best
    }

    /** What a player does by habit. */
    fun step() {
        val p = turn
        var left = held[p] and Ocho.playable(top, color, owed > 0)
        if (left == 0L) return pick(p)
        val h = if (p == 0) habits else theirs
        // How close to the end the next player is.
        val danger = when (sizes[after(p)]) { 1 -> 1f; 2 -> 0.6f; 3 -> 0.25f; else -> 0f }
        val isLate = sizes[p] <= 2
        var best = -1
        var bestScore = -1e9f
        while (left != 0L) {
            val card = left.countTrailingZeroBits()
            left = left and left - 1
            val own = Ocho.colorOf(card)
            val kind = if (card < Ocho.EIGHT) card % Ocho.KINDS else card
            var score = next(1024) / 1024f * h.noise
            if (own >= 0) score += h.sameColor * (colors[p][own] - 1)
            score += when (kind) {
                Ocho.EIGHT -> if (isLate) 0f else h.eight
                Ocho.PLUS_4 -> (if (isLate) 0f else h.plus4) + danger * h.threat * 2.5f
                Ocho.SHIELD -> if (isLate || owed > 0) 1f else h.shield
                Ocho.XRAY -> if (isLate) 0f else h.xray
                Ocho.SKIP -> h.skip + danger * h.threat
                Ocho.REVERSE -> h.reverse + if (n > 2 || reverseSkips) danger * h.threat else 0f
                Ocho.PLUS_2 -> h.plus2 + danger * h.threat
                Ocho.SKULL -> if (colors[p][0] > 1) h.skull else -h.skull
                Ocho.GHOST -> if (sizes[p] > 1 + sizes[after(p)]) h.ghost + danger * h.threat else -h.ghost
                else -> 0f
            }
            if (card < Ocho.EIGHT && held[p] and Ocho.sameKind(card) and (1L shl card).inv() != 0L) score += h.sameKind
            if (score > bestScore) {
                bestScore = score
                best = card
            }
        }
        play(p, best, if (Ocho.isJoker(best)) bestColor(p, best) else -1)
    }

    /** @return 1 when I win, 0 when another player does */
    fun finish(): Float {
        var turns = 0
        while (winner < 0) {
            if (++turns > LONGEST) return 1f / n
            step()
        }
        return if (winner == 0) 1f else 0f
    }

    /** What I know when it is my turn, for tests. */
    fun seen(withSpecial: Boolean): OchoState {
        val p = turn
        val gone = IntArray(Ocho.CARDS)
        for (i in 0 until pileSize) gone[pile[i]]++
        return OchoState(
            cards(p), (1 until n).map { OchoHidden(sizes[(p + it) % n]) }, top, 1 shl color, direction == 1 || n == 2, owed, gone, withSpecial
        )
    }

    fun cards(p: Int) = (0 until Ocho.CARDS).flatMap { card -> List(counts[p][card]) { card } }

    fun does(p: Int, action: OchoAction) = if (action.card == OchoAction.DRAW) pick(p) else play(p, action.card, action.color)

    private companion object {
        const val LONGEST = 400
    }
}
