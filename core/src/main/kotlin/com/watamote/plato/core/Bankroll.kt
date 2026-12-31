package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** The board of Bankroll, in the order of the walk that starts at the bottom left. */
object Bankroll {
    enum class Kind { START, CITY, PUBLIC, CHANCE, JAIL, AUCTION }

    /** @param group cities of the same color; -1 for the rest */
    class Square(val name: String, val kind: Kind, val group: Int = -1, val price: Int = 0) {
        val isForSale get() = kind == Kind.CITY || kind == Kind.PUBLIC
    }

    val squares: List<Square> = listOf(
        Square("START", Kind.START), city("RIO", 0, 100), city("DELHI", 0, 100), city("BANGKOK", 1, 130), public("HARBOR"),
        city("CAIRO", 1, 150), city("MADRID", 1, 150), Square("?", Kind.CHANCE), city("JAKARTA", 2, 170),
        city("BERLIN", 2, 180), city("MOSCOW", 3, 200), public("RAILWAY"), city("TORONTO", 3, 200), city("SEOUL", 3, 200),
        Square("JAIL", Kind.JAIL), city("ZURICH", 4, 250), city("RIYADH", 4, 250), city("SYDNEY", 5, 300), public("ELECTRICITY"),
        city("BEIJING", 5, 300), city("DUBAI", 5, 300), Square("AUCTION", Kind.AUCTION), city("PARIS", 6, 350),
        city("HONG KONG", 6, 350), city("LONDON", 7, 420), public("AIRPORT"), city("TOKYO", 7, 420), city("NEW YORK", 7, 450)
    )

    val count = squares.size
    val groups: List<IntArray> = (0..7).map { g -> squares.indices.filter { squares[it].group == g }.toIntArray() }
    const val JAIL = 14
    const val AUCTION = 21

    // From the rules that Plato publishes, https://platoapp.com/en/games/bankroll
    const val SALARY = 200
    const val BAIL = 150
    const val JAIL_TURNS = 3
    const val MAX_BUILDINGS = 3
    /** For both players of an exchange. */
    const val AUCTION_BONUS = 100
    /** Below that, a player is out. */
    const val LOWEST_CASH = -500

    fun salePrice(price: Int) = price * 4 / 5

    private fun city(name: String, group: Int, price: Int) = Square(name, Kind.CITY, group, price)
    // Not written on the board: a guess.
    private fun public(name: String) = Square(name, Kind.PUBLIC, price = 200)
}

/**
 * What is known of the prices. Few were seen: the rest is guessed from the price of the city, until
 * it shows up in a game.
 */
class BankrollFacts {
    /** What the card of a city says. */
    data class Card(
        val price: Int, val rent: Int, val building: Int,
        /** What one, two and three buildings add to the rent. */
        val extras: List<Int>
    )

    private val cards = Array(Bankroll.count) { guess(Bankroll.squares[it]) }
    private val isSeen = BooleanArray(Bankroll.count)
    /** How many times more a city brings when its owner has the whole color: a guess, until it is seen. */
    var fullColor = 2f
        private set

    init {
        learn(2, Card(100, 10, 50, listOf(30, 90, 160)))
        learn(6, Card(150, 15, 80, listOf(60, 150, 350)))
    }

    operator fun get(square: Int): Card = cards[square]

    /** @return whether that is new */
    fun learn(square: Int, card: Card): Boolean {
        if (isSeen[square] && cards[square] == card || card.price <= 0 || card.extras.size != 3) return false
        cards[square] = card
        isSeen[square] = true
        return true
    }

    /** @param rent of a square whose owner has nothing else like it */
    fun learnRent(square: Int, rent: Int): Boolean {
        if (rent <= 0 || cards[square].rent == rent) return false
        cards[square] = cards[square].copy(rent = rent)
        return true
    }

    /** @param rents of all the cities of a color, that somebody owns but that have no buildings yet */
    fun learnFullColor(rents: Map<Int, Int>): Boolean {
        val factors = rents.map { (square, rent) -> rent / cards[square].rent.toFloat() }
        val factor = factors.average().toFloat()
        if (factors.any { abs(it - factor) > 0.15f * factor } || factor !in 1.1f..5f || abs(factor - fullColor) < 0.05f) return false
        fullColor = factor
        return true
    }

    fun save() = cards.indices.filter { Bankroll.squares[it].isForSale }.joinToString(";", "$fullColor;") { i ->
        cards[i].run { (listOf(i, if (isSeen[i]) 1 else 0, price, rent, building) + extras).joinToString(",") }
    }

    companion object {
        fun load(text: String) = BankrollFacts().apply {
            val parts = text.split(';')
            parts[0].toFloatOrNull()?.takeIf { it in 1f..5f }?.let { fullColor = it }
            for (part in parts.drop(1)) {
                val n = part.split(',').mapNotNull { it.toIntOrNull() }
                if (n.size < 5 || n[0] !in cards.indices || !Bankroll.squares[n[0]].isForSale) continue
                if (n[1] == 1) learn(n[0], Card(n[2], n[3], n[4], n.drop(5))) else learnRent(n[0], n[3])
            }
        }

        private fun guess(s: Bankroll.Square): Card {
            if (s.kind == Bankroll.Kind.PUBLIC) return Card(s.price, 50, 0, listOf(0, 0, 0))
            // The rents of 200, 250 and 300 were seen, the rest follows the same curve.
            fun at(vararg known: Int) = between(s.price.coerceAtLeast(100), known)
            return Card(s.price, at(10, 15, 30, 35, 80, 100, 130), at(50, 80, 110, 130, 150, 180, 220), listOf(
                at(30, 60, 100, 130, 200, 250, 320), at(90, 150, 260, 350, 500, 600, 750), at(160, 350, 500, 650, 900, 1050, 1300)
            ))
        }

        private val PRICES = intArrayOf(100, 150, 200, 250, 300, 350, 450)

        private fun between(price: Int, known: IntArray): Int {
            val i = PRICES.indexOfFirst { it >= price }.coerceAtLeast(1)
            val share = (price - PRICES[i - 1]) / (PRICES[i] - PRICES[i - 1]).toFloat()
            return ((known[i - 1] + (known[i] - known[i - 1]) * share) / 5).roundToInt() * 5
        }
    }
}

/**
 * A game in progress. Player 0 is me.
 * @param owner of each square: the number of a player, or -1
 * @param shown the rent written on each square, or 0 when it could not be read
 * @param jail turns still to spend there
 * @param turnsLeft for each player, this one included
 */
class BankrollState(
    val cash: IntArray,
    val at: IntArray,
    val owner: IntArray = IntArray(Bankroll.count) { -1 },
    val buildings: IntArray = IntArray(Bankroll.count),
    val shown: IntArray = IntArray(Bankroll.count),
    val jail: IntArray = IntArray(cash.size),
    val turnsLeft: Int = 30,
    val goal: Int = 3000
) {
    val players get() = cash.size

    fun copy(cash: IntArray, at: IntArray) = BankrollState(cash, at, owner, buildings, shown, jail, turnsLeft, goal)

    fun hasColor(player: Int, square: Int): Boolean {
        val group = Bankroll.squares[square].group
        return group >= 0 && Bankroll.groups[group].all { owner[it] == player }
    }

    fun rent(square: Int, facts: BankrollFacts): Int {
        val player = owner[square]
        if (shown[square] > 0 || player < 0) return shown[square]
        val card = facts[square]
        if (Bankroll.squares[square].group < 0) {
            return card.rent * owner.indices.count { owner[it] == player && Bankroll.squares[it].kind == Bankroll.Kind.PUBLIC }
        }
        val rent = if (hasColor(player, square)) (card.rent * facts.fullColor).roundToInt() else card.rent
        return rent + if (buildings[square] > 0) card.extras[buildings[square] - 1] else 0
    }

    fun worth(player: Int, facts: BankrollFacts) = cash[player] +
        owner.indices.filter { owner[it] == player }.sumOf { facts[it].price + buildings[it] * facts[it].building }

    override fun equals(other: Any?) = other is BankrollState && turnsLeft == other.turnsLeft && goal == other.goal &&
        cash.contentEquals(other.cash) && at.contentEquals(other.at) && owner.contentEquals(other.owner) &&
        buildings.contentEquals(other.buildings) && shown.contentEquals(other.shown) && jail.contentEquals(other.jail)

    override fun hashCode() = 31 * (31 * cash.contentHashCode() + at.contentHashCode()) + owner.contentHashCode()
}
