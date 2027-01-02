package com.watamote.plato.core

/**
 * Remembers a game of Ocho: the cards that were played, and what the other players showed that they
 * do not have by drawing.
 * @param rules what earlier games taught
 */
class OchoTracker(var rules: OchoRules = OchoRules(), var withSpecial: Boolean = false) {
    private val gone = IntArray(Ocho.CARDS)
    /** For each other player, one mask by card: see [OchoHidden]. */
    private var others: List<ArrayList<Long>> = emptyList()
    private var top = -1
    /** The colors that [top] may ask for, one bit for each. */
    private var colors = 0
    /** What the plus cards on top add up to, less what was drawn. */
    private var owed = 0
    /** The other players who drew since [top] was played. */
    private var drawers = emptySet<Int>()
    /** My cards at the last look. */
    private var myCards: List<Int> = emptyList()
    /** My cards at my last turn, and what I was told to do then. */
    private var hand: List<Int> = emptyList()
    private var advised: OchoAction? = null
    private var myTop = -1
    private var myOthers: List<Int> = emptyList()
    private var isClockwise = true

    private val counts get() = others.map { it.size }

    private fun start(table: OchoSight) {
        gone.fill(0)
        others = table.others.map { o -> ArrayList(List(o.cards) { 0L }) }
        top = -1
        owed = 0
        hand = emptyList()
        advised = null
        myTop = -1
        myCards = table.hand.map { it.card }
        play(table.top.card)
        owed = 0
    }

    private fun play(card: Int) {
        top = card
        drawers = emptySet()
        gone[card]++
        if (Ocho.isSpecial(card)) withSpecial = true
        colors = Ocho.colorOf(card).let { if (it >= 0) 1 shl it else 15 }
        owed = if (Ocho.plus(card) > 0) owed + Ocho.plus(card) else 0
    }

    /** What can be seen at any time, even when it is not my turn. */
    fun watch(table: OchoSight) {
        val now = table.others.map { it.cards }
        if (top < 0 || now.size != others.size || isNewGame(table)) return start(table)
        table.isClockwise?.let { isClockwise = it }
        val less = now.indices.any { now[it] < others[it].size }
        val mine = table.hand.map { it.card }
        // The same card once more: there are two of each.
        val isPlayed = table.top.card != top || less || mine.count { it == top } < myCards.count { it == top }
        val card = table.top.card
        val isMine = isPlayed && mine.count { it == card } < myCards.count { it == card }
        // These can make the one who plays them draw, who then has one card more.
        if (isPlayed && !isMine && !less && (card == Ocho.SKULL || card == Ocho.GHOST)) {
            val player = now.indices.singleOrNull { now[it] == others[it].size + 1 }
            if (player != null) lose(others[player], card) else others.forEach { it.fill(0L) }
        }
        if (mine.size > myCards.size) owed = maxOf(0, owed - (mine.size - myCards.size))
        myCards = mine
        // What they did comes after that.
        if (isMine) play(card)
        for (i in now.indices) {
            val cards = others[i]
            val drawn = now[i] - cards.size
            if (drawn > 0) {
                val lacks = lacks(card, i in drawers)
                for (k in cards.indices) cards[k] = cards[k] or lacks
                repeat(drawn) { cards.add(0L) }
                owed = maxOf(0, owed - drawn)
                drawers = drawers + i
            }
            repeat(-drawn) { lose(cards, card) }
        }
        if (isPlayed && !isMine) play(card)
    }

    /**
     * What a player who draws does not have, when [top] is what they had to follow.
     * @param now the card that is on top after that
     * @param isMore they drew already since [top] was played: several cards do not always come at once
     */
    private fun lacks(now: Int, isMore: Boolean): Long {
        val color = if (colors.countOneBits() == 1) colors.countTrailingZeroBits() else -1
        return when {
            now == Ocho.SKULL -> if (isMore) 0L else Ocho.ofColor(Ocho.Color.RED.ordinal)
            // It makes the one who has the fewest cards draw, and a shield the one who attacked.
            now == Ocho.GHOST || now == Ocho.SHIELD && top != Ocho.SHIELD -> 0L
            owed > 0 -> if (isMore) 0L else Ocho.playable(top, color, true)
            // The end of what they owed.
            Ocho.plus(top) > 0 && isMore -> 0L
            color >= 0 -> Ocho.playable(top, color, false)
            else -> 0L
        }
    }

    /** One card less, which may be [card]. */
    private fun lose(cards: ArrayList<Long>, card: Int) {
        val may = cards.indices.filter { cards[it] shr card and 1L == 0L }.ifEmpty { cards.indices.toList() }
        // The one that we know the most about: then nothing is said that could be wrong.
        cards.removeAt(may.maxByOrNull { cards[it].countOneBits() } ?: return)
    }

    private fun isNewGame(table: OchoSight) = gone.sum() > 1 && table.others.all { it.cards == Ocho.DEALT } &&
        (table.hand.isEmpty() || table.hand.size == Ocho.DEALT) && table.top.card != top && others.any { it.size < Ocho.DEALT - 2 || it.size > Ocho.DEALT }

    /**
     * Whether nothing happened since my last turn, except what I did: the game can be late to say that
     * it is the turn of another player.
     */
    fun isLate(sight: OchoSight) = isAfterMine(sight) && !isAgain(sight.top.card)

    private fun isAfterMine(sight: OchoSight): Boolean {
        if (hand.isEmpty() || sight.others.map { it.cards } != myOthers) return false
        val mine = sight.hand.map { it.card }
        val now = sight.top.card
        return if (now == myTop) mine.sorted() != hand.sorted() else hand.count { it == now } > mine.count { it == now }
    }

    /** With two players, these cards bring the turn back to me. */
    private fun isAgain(mine: Int) = others.size == 1 && mine != myTop &&
        (Ocho.kindOf(mine) == Ocho.SKIP || Ocho.kindOf(mine) == Ocho.REVERSE && rules.reverseSkips == true)

    /** The card that I do not have any more. */
    private fun lost(mine: List<Int>): Int? {
        val left = hand.toMutableList()
        for (card in mine) left.remove(card)
        return left.singleOrNull()
    }

    /**
     * When it is my turn.
     * @param lasts nothing has changed for long enough to be sure that it is, even if [isLate]
     * @return what is known of the game, to choose a card
     */
    fun update(sight: OchoSight, lasts: Boolean = true): OchoState {
        val isAgain = isAfterMine(sight)
        val mine = sight.hand.map { it.card }
        val played = if (hand.isEmpty() || mine.size >= hand.size) null else lost(mine)
        if (sight.others.size == 1 && hand.isNotEmpty()) learn(sight, mine, played, isAgain && lasts)
        watch(sight)
        // The color that I asked for, when nobody played since.
        if (Ocho.colorOf(top) < 0 && played == top && isAgain) advised?.takeIf { it.card == top && it.color >= 0 }?.let { colors = 1 shl it.color }
        val isOwed = isOwed(sight)
        if (!isOwed) owed = 0 else if (owed == 0) owed = Ocho.plus(top)
        if (Ocho.colorOf(top) < 0 && !isOwed) colors = askedColors(sight)
        if (mine.any(Ocho::isSpecial)) withSpecial = true
        hand = mine
        myTop = top
        myOthers = counts
        advised = null
        // The pile was shuffled again when there is nothing left to draw.
        val inDeck = (0 until Ocho.CARDS).sumOf { Ocho.copies(it, withSpecial) } - gone.sum() - mine.size - counts.sum()
        if (inDeck < 0) {
            gone.fill(0)
            gone[top] = 1
        }
        return OchoState(mine, others.map { OchoHidden(it.toLongArray()) }, top, colors, isClockwise, owed, gone.copyOf(), withSpecial)
    }

    /** What I am told to play. */
    fun advise(action: OchoAction) {
        advised = action
    }

    /** Whether I have to draw or to answer: what the game lets me play tells it, if possible. */
    private fun isOwed(sight: OchoSight): Boolean {
        if (Ocho.plus(top) == 0) return false
        val color = if (colors.countOneBits() == 1) colors.countTrailingZeroBits() else -1
        val ifNot = Ocho.playable(top, color, false)
        val ifOwed = Ocho.playable(top, color, true)
        val only = sight.hand.filter { (ifNot and ifOwed.inv()) shr it.card and 1L != 0L }
        return if (only.isNotEmpty()) only.none { it.isLit } else owed > 0
    }

    /** After a joker, the cards that can be played tell the color. */
    private fun askedColors(sight: OchoSight): Int {
        if (colors.countOneBits() == 1) return colors
        val lit = sight.hand.filter { it.isLit && Ocho.colorOf(it.card) >= 0 }.fold(0) { m, c -> m or (1 shl Ocho.colorOf(c.card)) }
        if (lit != 0) return lit
        val dark = sight.hand.filter { !it.isLit && Ocho.colorOf(it.card) >= 0 }.fold(0) { m, c -> m or (1 shl Ocho.colorOf(c.card)) }
        return (15 and dark.inv()).takeIf { it != 0 } ?: 15
    }

    /** With two players: what happened after my last turn tells two of the rules. */
    private fun learn(sight: OchoSight, mine: List<Int>, played: Int?, isAgain: Boolean) {
        val moved = sight.others.map { it.cards } != myOthers || sight.top.card != (played ?: myTop)
        if (played != null && Ocho.kindOf(played) == Ocho.REVERSE) {
            if (isAgain) rules = rules.copy(reverseSkips = true) else if (moved) rules = rules.copy(reverseSkips = false)
        }
        if (mine.size == hand.size + 1 && sight.top.card == myTop) {
            val new = mine.toMutableList().apply { for (card in hand) remove(card) }.singleOrNull() ?: return
            val isPlayable = sight.hand.any { it.card == new && it.isLit }
            if (isAgain && isPlayable) rules = rules.copy(playsDrawn = true) else if (moved && isPlayable) rules = rules.copy(playsDrawn = false)
        }
    }
}
