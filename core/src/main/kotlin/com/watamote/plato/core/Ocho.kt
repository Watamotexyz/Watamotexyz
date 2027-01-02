package com.watamote.plato.core

/**
 * The cards of Ocho, by their number: the twelve of each color, then those without any color, then
 * two special ones that have a color.
 */
object Ocho {
    enum class Color { RED, YELLOW, GREEN, BLUE }

    /** Cards of each color: 0 to 7, 9, then these. */
    const val KINDS = 12
    const val NINE = 8
    const val SKIP = 9
    const val REVERSE = 10
    const val PLUS_2 = 11

    const val EIGHT = 48
    const val PLUS_4 = 49
    /** Special cards: some games do not have them. */
    const val SHIELD = 50
    const val XRAY = 51
    /** Red. Whoever has no red card draws two. */
    const val SKULL = 52
    /** Blue. Whoever has the fewest cards draws two. */
    const val GHOST = 53
    const val CARDS = 54

    /** Everybody starts with that many. */
    const val DEALT = 8

    fun card(color: Color, kind: Int) = color.ordinal * KINDS + kind

    /** The number of its [Color], or -1 for those that take the one that the player wants. */
    fun colorOf(card: Int) = when {
        card < EIGHT -> card / KINDS
        card == SKULL -> Color.RED.ordinal
        card == GHOST -> Color.BLUE.ordinal
        else -> -1
    }

    /** The same for two cards with the same number or the same symbol. */
    fun kindOf(card: Int) = if (card < EIGHT) card % KINDS else card

    fun isJoker(card: Int) = card in EIGHT..XRAY
    fun isSpecial(card: Int) = card >= SHIELD
    fun plus(card: Int) = if (card == PLUS_4) 4 else if (card < EIGHT && card % KINDS == PLUS_2) 2 else 0

    /**
     * How many of each card there are. Plato does not say it: like in the game it is made after, where
     * 8 is a number, and a few of each special card.
     */
    fun copies(card: Int, withSpecial: Boolean) = when {
        card < EIGHT -> if (card % KINDS == 0) 1 else 2
        card <= PLUS_4 -> 4
        else -> if (withSpecial) 2 else 0
    }

    private val sameKind = LongArray(CARDS) { a -> mask { b -> kindOf(a) == kindOf(b) } }
    private val sameColor = LongArray(4) { color -> mask { colorOf(it) == color } }
    private val jokers = mask(::isJoker)
    private val plus2 = mask { plus(it) == 2 }

    fun sameKind(card: Int) = sameKind[card]
    fun ofColor(color: Int) = sameColor[color]

    private fun mask(isIn: (Int) -> Boolean) = (0 until CARDS).filter(isIn).fold(0L) { all, card -> all or (1L shl card) }

    /**
     * The cards that can be played, one bit for each.
     * @param top of the pile
     * @param color to follow: the one that was chosen, after a joker
     * @param isOwed the player has to draw what [top] says, or to answer
     */
    fun playable(top: Int, color: Int, isOwed: Boolean): Long = when {
        !isOwed -> sameKind[top] or jokers or if (color >= 0) sameColor[color] else 0L
        plus(top) == 2 -> plus2 or (1L shl PLUS_4) or (1L shl SHIELD)
        else -> (plus2 and if (color >= 0) sameColor[color] else 0L) or (1L shl PLUS_4) or (1L shl SHIELD)
    }

    /** For tests and to look for errors. */
    fun name(card: Int): String {
        val kind = when (kindOf(card)) {
            in 0..7 -> "${card % KINDS}"
            NINE -> "9"
            SKIP -> "skip"
            REVERSE -> "reverse"
            PLUS_2 -> "+2"
            EIGHT -> return "8"
            PLUS_4 -> return "+4"
            SHIELD -> return "shield"
            XRAY -> return "x-ray"
            SKULL -> return "skull"
            else -> return "ghost"
        }
        return "${Color.entries[colorOf(card)].name.lowercase()} $kind"
    }
}
