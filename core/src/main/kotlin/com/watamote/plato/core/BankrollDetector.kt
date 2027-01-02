package com.watamote.plato.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where the board of Bankroll is on the screen: as wide as it.
 * @param unit pixels for one pixel of a screen that is 720 wide, where everything was measured
 * @param light 1, or less while a card is open over the darkened game
 */
data class BankrollGrid(val top: Float, val unit: Float, val light: Float) {
    val isDark get() = light < 0.85f

    /** The same one in a picture with [scale] times more pixels in each direction. */
    fun scaled(scale: Float) = BankrollGrid(top * scale, unit * scale, light)

    /** The top left corner of a square. */
    fun corner(square: Int) = Pt(COLUMN[square] * PITCH * unit, top + ROW[square] * PITCH * unit)

    fun center(square: Int) = corner(square).let { Pt(it.x + SIZE / 2 * unit, it.y + SIZE / 2 * unit) }

    internal fun part(square: Int, left: Float, top: Float, right: Float, bottom: Float) = corner(square).let {
        Area((it.x + left * unit).toInt(), (it.y + top * unit).toInt(), (it.x + right * unit).roundToInt(), (it.y + bottom * unit).roundToInt())
    }

    companion object {
        /** Of a square, without the white line between two of them. */
        const val SIZE = 87f
        const val PITCH = (720 - SIZE) / 7
        const val WIDTH = 720f

        /** The walk goes up on the left, then to the right, down, and back at the bottom. */
        private val COLUMN = IntArray(Bankroll.count) { if (it < 7) 0 else if (it < 14) it - 7 else if (it < 21) 7 else 28 - it }
        private val ROW = IntArray(Bankroll.count) { if (it < 7) 7 - it else if (it < 14) 0 else if (it < 21) it - 14 else 7 }
    }
}

/** What a picture of the game says. */
class BankrollSight(
    val grid: BankrollGrid,
    /** Of each player; the first one is me. */
    val colors: IntArray,
    /** In dollars, like [worth]: what they have, and what everything they own is worth. */
    val cash: IntArray,
    val worth: IntArray,
    /** The square of each player, or -1 when it was not found. */
    val at: IntArray,
    /** The owner of each square, -1 for nobody, or [HIDDEN]. */
    val owner: IntArray,
    /** The rent written on each square, or 0. */
    val shown: IntArray,
    /** Rounds, or 0 when it is not written. */
    val turnsLeft: Int,
    /** 0 when it could not be read. */
    val goal: Int,
    val offer: BankrollOffer?,
    /** The big button under the board. */
    val roll: Area?
) {
    /** Whether [other] shows the same moment of the game: what cannot be read in one of them does not count. */
    fun isLike(other: BankrollSight) = cash.contentEquals(other.cash) && worth.contentEquals(other.worth) &&
        at.indices.all { at[it] < 0 || other.at[it] < 0 || at[it] == other.at[it] } &&
        owner.indices.all { owner[it] == other.owner[it] || owner[it] == HIDDEN || other.owner[it] == HIDDEN }

    companion object {
        /** Pawns hide it. */
        const val HIDDEN = -2
    }
}

/** The card of a city that I can buy. */
class BankrollOffer(
    val square: Int,
    /** What is written on it, when all of it could be read. */
    val card: BankrollFacts.Card?,
    val buy: Area,
    val pass: Area
)

/** The buttons that say what can be done now. */
data class BankrollButtons(
    val buy: Area?, val pass: Area?, val roll: Area?,
    /** The game writes so under my picture. */
    val isMyTurn: Boolean
) {
    /** The same ones in a picture with [scale] times more pixels in each direction. */
    fun scaled(scale: Float): BankrollButtons {
        fun big(a: Area?) = a?.run { Area((left * scale).toInt(), (top * scale).toInt(), (right * scale).toInt(), (bottom * scale).toInt()) }
        return BankrollButtons(big(buy), big(pass), big(roll), isMyTurn)
    }

    fun isLike(other: BankrollButtons?): Boolean {
        fun same(p: Area?, q: Area?) = if (p == null || q == null) p == q else {
            abs(p.left - q.left) + abs(p.top - q.top) + abs(p.right - q.right) + abs(p.bottom - q.bottom) <= 4
        }
        return other != null && isMyTurn == other.isMyTurn && same(buy, other.buy) && same(pass, other.pass) && same(roll, other.roll)
    }
}

/** Reads a game of Bankroll. */
object BankrollDetector {
    private val cities = Bankroll.squares.indices.filter { Bankroll.squares[it].group >= 0 }

    /** The part of a city with its name, then the part with its price, for each group. */
    private val dark = intArrayOf(0x8ebb44, 0x58b4f5, 0xae3f6a, 0xf39704, 0x1c906d, 0x905422, 0x6f3ebc, 0xfb532f)
    private val light = intArrayOf(0xa8cb6d, 0x9ed5fc, 0xda4f86, 0xfcbd5c, 0x5ed2ad, 0xde9b67, 0xae7cf5, 0xfb8b75)

    private fun Int.dimmed(k: Float) = argb((red * k).toInt(), (green * k).toInt(), (blue * k).toInt())

    /**
     * Any size of picture.
     * @param known where it was before, to look there first
     */
    fun findGrid(f: Frame, known: BankrollGrid? = null): BankrollGrid? {
        val unit = f.width / BankrollGrid.WIDTH
        if (known != null) lightOf(f, known.top, unit)?.let { return BankrollGrid(known.top, unit, it) }
        var first = -1
        var last = -1
        for (top in 0..f.height - f.width) {
            if (lightOf(f, top.toFloat(), unit) == null) continue
            if (first < 0) first = top else if (top - last > 1) break
            last = top
        }
        if (first < 0) return null
        val top = (first + maxOf(first, last)) / 2f
        return BankrollGrid(top, unit, lightOf(f, top, unit) ?: return null)
    }

    /** How light the picture is if the board is there, or null. */
    private fun lightOf(f: Frame, top: Float, unit: Float): Float? {
        val grid = BankrollGrid(top, unit, 1f)
        var sum = 0f
        var seen = 0
        for ((n, i) in cities.withIndex()) {
            val group = Bankroll.squares[i].group
            val corner = grid.corner(i)
            // On the left edge of the city, where neither text nor pawns go: near its top, then near its bottom.
            val x = (corner.x + 4.5f * unit).toInt()
            val high = f.at(x, (corner.y + 5 * unit).toInt())
            val low = f.at(x, (corner.y + 81 * unit).toInt())
            val k = (low.red + low.green + low.blue) / dark[group].let { it.red + it.green + it.blue }.toFloat()
            if (k in 0.45f..1.1f && low.near(dark[group].dimmed(k), 24) && high.near(light[group].dimmed(k), 40)) {
                sum += k
                seen++
            }
            if (n - seen > cities.size - ENOUGH) return null
        }
        return sum / seen
    }

    /** The buttons, wherever they are. [f] can be a small picture. */
    fun findButtons(f: Frame, g: BankrollGrid): BankrollButtons {
        val u = g.unit
        val badge = Area(0, (g.top + 872 * u).toInt(), f.width, minOf(f.height, (g.top + 930 * u).toInt()))
        val isMyTurn = blocks(f, badge, BLUE.dimmed(g.light)).any { it.width > 80 * u && it.width < 300 * u }
        if (g.isDark) {
            val card = Area((100 * u).toInt(), (g.top + 400 * u).toInt(), (620 * u).toInt(), (g.top + 660 * u).toInt())
            val buy = blocks(f, card, BLUE).firstOrNull { it.width > 110 * u && it.height in (40 * u).toInt()..(110 * u).toInt() }
            val pass = blocks(f, card, GREY).firstOrNull {
                buy != null && it.width > 110 * u && it.right < buy.left && abs(it.top - buy.top) < 8 * u && abs(it.bottom - buy.bottom) < 8 * u
            }
            return BankrollButtons(buy, pass, null, isMyTurn)
        }
        val under = Area(0, (g.top + 730 * u).toInt(), f.width, minOf(f.height, (g.top + 1000 * u).toInt()))
        return BankrollButtons(null, null, blocks(f, under, BLUE).firstOrNull { it.width > 200 * u && it.height > 65 * u }, isMyTurn)
    }

    /** Rectangles of a color, in which something is written. */
    private fun blocks(f: Frame, a: Area, color: Int): List<Area> {
        if (a.height <= 0) return emptyList()
        val mask = BooleanArray(a.width * a.height) { f.at(a.left + it % a.width, a.top + it / a.width).near(color, 45) }
        return Grid.blobs(mask, a.width, a.height, a.width * a.width / 100).filter { it.fill > 0.6f }
            .map { Area(a.left + it.minX, a.top + it.minY, a.left + it.maxX + 1, a.top + it.maxY + 1) }
    }

    /**
     * Reads everything.
     * @param sharp the whole screen, with all its pixels
     * @param g the board in it
     * @return null when it is not clear who plays and with how much money
     */
    fun read(sharp: Frame, g: BankrollGrid, buttons: BankrollButtons = findButtons(sharp, g)): BankrollSight? {
        val header = Parallel.start { readHeader(sharp, g) }
        val panels = findPanels(sharp, g)
        if (panels.size < 2) return null
        val pawns = findPawns(sharp, g, panels.map { it.color })
        val me = pawns.firstOrNull { it.isMine }?.player ?: panels.indices.maxByOrNull { panels[it].token.x }!!
        val players = listOf(me) + (panels.indices - me)
        val colors = IntArray(players.size) { panels[players[it]].color }

        val owner = IntArray(Bankroll.count) { -1 }
        val shown = IntArray(Bankroll.count)
        Parallel.map(owner.size) { i ->
            if (!Bankroll.squares[i].isForSale) return@map
            owner[i] = findOwner(sharp, g, i, colors)
            if (owner[i] >= 0 && pawns.none { it.square == i }) shown[i] = readRent(sharp, g, i, colors[owner[i]])
        }
        val at = IntArray(players.size) { p -> pawns.firstOrNull { it.player == players[p] }?.square ?: -1 }
        val (goal, turns) = header.value
        return BankrollSight(
            g, colors, IntArray(players.size) { panels[players[it]].cash }, IntArray(players.size) { panels[players[it]].worth },
            at, owner, shown, turns, goal, readOffer(sharp, g, buttons, at[0], owner), buttons.roll
        )
    }

    // --- Players ---

    private class Token(val x: Float, val y: Float, val color: Int)
    private class Panel(val token: Token, val color: Int, val cash: Int, val worth: Int)
    private class Pawn(val player: Int, val square: Int, val isMine: Boolean)

    /** "$35 ($1,035)" next to a token of the color of each player, under the board and maybe over it. */
    private fun findPanels(f: Frame, g: BankrollGrid): List<Panel> {
        val u = g.unit
        val zones = listOf(730f to 1000f, -240f to -5f).map { (from, to) ->
            Area(0, (g.top + from * u).toInt().coerceIn(0, f.height), f.width, (g.top + to * u).toInt().coerceIn(0, f.height))
        }
        val tokens = zones.flatMap { findTokens(f, g, it) }
        val amounts = Parallel.map(zones.size) { readGreen(f, g, zones[it]) }.flatten().mapNotNull { worth ->
            val line = Area((worth.area.left - 190 * u).toInt(), worth.area.top - (4 * u).toInt(), worth.area.left - (4 * u).toInt(), worth.area.bottom + (6 * u).toInt())
            readCash(f, g, line)?.let { Triple(it, worth.value, worth.area) }
        }
        return tokens.mapNotNull { t ->
            val (cash, worth, _) = amounts.minByOrNull { (_, _, a) -> hypot((a.left + a.right) / 2f - 60 * u - t.x, a.top - t.y) } ?: return@mapNotNull null
            Panel(t, t.color, cash, worth)
        }.distinctBy { it.cash to it.worth to it.color }
    }

    private fun readCash(f: Frame, g: BankrollGrid, line: Area): Int? {
        val cash = NumberReader.read(f, line, CASH_DIGIT * g.unit, OpenSans.BOLD) { whiteInk(it, g.light) }.lastOrNull { it.isMoney } ?: return null
        // Below zero, a line comes before or after the "$".
        val height = cash.area.height
        val before = Area(cash.area.left - height, cash.area.top + height / 3, cash.area.left - 1, cash.area.bottom - height / 4)
        val dashes = (before.top until before.bottom).maxOfOrNull { y -> (before.left until before.right).count { x -> x >= 0 && whiteInk(f.at(x, y), g.light) > 0.6f } } ?: 0
        return if (dashes > 0.22f * height) -cash.value else cash.value
    }

    /** The amounts written in green, line after line. */
    private fun readGreen(f: Frame, g: BankrollGrid, zone: Area): List<Written> {
        val found = ArrayList<Written>()
        val margin = (4 * g.unit).toInt()
        var start = -1
        for (y in zone.top..zone.bottom) {
            val isWritten = y < zone.bottom && (zone.left until zone.right).count { greenInk(f.pixels[y * f.width + it], g.light) > 0.6f } > 1
            if (isWritten && start < 0) start = y
            if (isWritten || start < 0) continue
            if (y - start in (0.7f * CASH_DIGIT * g.unit).toInt()..(3 * CASH_DIGIT * g.unit).toInt()) {
                val line = Area(zone.left, start - margin, zone.right, y + margin)
                found.addAll(NumberReader.read(f, line, CASH_DIGIT * g.unit, OpenSans.BOLD) { greenInk(it, g.light) }.filter { it.isMoney })
            }
            start = -1
        }
        return found
    }

    /** On the dark ground of the game. */
    private fun whiteInk(c: Int, light: Float) = ((minOf(c.red, c.green, c.blue) - 80 * light) / (175 * light)).coerceIn(0f, 1f)

    /** How light it is tells more than the color: that is a bit spread in a video. */
    private fun greenInk(c: Int, light: Float): Float {
        val green = c.green - c.red
        if (green < 14 * light || c.blue > 110 * light + 0.5f * green) return 0f
        return ((lightness(c) - 82 * light) / (76 * light)).coerceIn(0f, 1f)
    }

    private fun lightness(c: Int) = 0.3f * c.red + 0.59f * c.green + 0.11f * c.blue

    /** Circles of one color inside a white one. */
    private fun findTokens(f: Frame, g: BankrollGrid, zone: Area): List<Token> {
        val found = ArrayList<Token>()
        val u = g.unit
        val step = maxOf(1, (3 * u).toInt())
        val margin = (24 * u).toInt()
        for (y in zone.top + margin until zone.bottom - margin step step) for (x in zone.left + margin until zone.right - margin step step) {
            val color = f.at(x, y)
            if (maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue) < 90 * g.light) continue
            if (found.any { hypot(it.x - x, it.y - y) < 30 * u }) continue
            if (!isToken(f, g.light, x.toFloat(), y.toFloat(), u, color, false)) continue
            val at = centerOf(f, g.light, x, y, u, color)
            found.add(Token(at.x, at.y, f.at(at.x.toInt(), at.y.toInt()).takeIf { it.near(color, 60) } ?: color))
        }
        return found
    }

    private fun centerOf(f: Frame, light: Float, x: Int, y: Int, u: Float, color: Int): Pt {
        val reach = (6 * u).toInt()
        var n = 0
        var sumX = 0
        var sumY = 0
        for (dy in -reach..reach) for (dx in -reach..reach) if (isToken(f, light, (x + dx).toFloat(), (y + dy).toFloat(), u, color, false)) {
            n++
            sumX += x + dx
            sumY += y + dy
        }
        return if (n == 0) Pt(x.toFloat(), y.toFloat()) else Pt(sumX / n.toFloat(), sumY / n.toFloat())
    }

    /**
     * @param u size of the pawn: the [BankrollGrid.unit], or less when several share a square
     * @param hasTick there can be a tick on it, which mine has on the board
     */
    private fun isToken(f: Frame, light: Float, x: Float, y: Float, u: Float, color: Int, hasTick: Boolean): Boolean {
        var wrong = 0
        for (k in 0 until RING) for (r in WHITE_RINGS) {
            if (!isWhite(f.at((x + r * u * COS[k]).toInt(), (y + r * u * SIN[k]).toInt()), light) && ++wrong > 3) return false
        }
        val disk = if (hasTick) DISK_EDGE else DISK_RINGS
        var colored = 0
        for (k in 0 until RING) for (r in disk) {
            if (isPaint(f.at((x + r * u * COS[k]).toInt(), (y + r * u * SIN[k]).toInt()), color)) colored++
        }
        return colored >= (if (hasTick) 0.55f else 0.8f) * RING * disk.size
    }

    /** Whether it is this color, or a mix of it and of some white or black next to it: a video blurs them. */
    private fun isPaint(c: Int, color: Int): Boolean {
        if (c.near(color, 60)) return true
        val whole = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
        val low = minOf(c.red, c.green, c.blue)
        val share = (maxOf(c.red, c.green, c.blue) - low) / whole.toFloat()
        if (share < 0.45f || share > 1.15f) return false
        val ground = minOf(color.red, color.green, color.blue)
        fun isLike(part: Int, of: Int) = abs(part - low - (of - ground) * share) < 0.15f * whole
        return isLike(c.red, color.red) && isLike(c.green, color.green) && isLike(c.blue, color.blue)
    }

    private fun isWhite(c: Int, light: Float) = minOf(c.red, c.green, c.blue) > 222 * light

    private fun findPawns(f: Frame, g: BankrollGrid, colors: List<Int>) =
        Parallel.map(colors.size) { findPawn(f, g, it, colors[it]) }.filterNotNull().sortedBy { it.square }

    private fun findPawn(f: Frame, g: BankrollGrid, player: Int, color: Int): Pawn? {
        for (i in 0 until Bankroll.count) {
            val corner = g.corner(i)
            for (size in PAWN_SIZES) {
                val u = g.unit * size
                val step = maxOf(1f, 2 * u)
                val edge = (DISK_EDGE[0] * u).toInt()
                var n = 0
                var sumX = 0f
                var sumY = 0f
                var y = corner.y
                while (y < corner.y + 66 * g.unit) {
                    var x = corner.x + 10 * g.unit
                    while (x < corner.x + 78 * g.unit) {
                        val isColored = isPaint(f.at(x.toInt(), y.toInt() - edge), color) || isPaint(f.at(x.toInt(), y.toInt() + edge), color)
                        if (isColored && isToken(f, g.light, x, y, u, color, true)) {
                            n++
                            sumX += x
                            sumY += y
                        }
                        x += step
                    }
                    y += step
                }
                if (n > 0) return Pawn(player, i, hasTick(f, g.light, sumX / n, sumY / n, u))
            }
        }
        return null
    }

    private fun hasTick(f: Frame, light: Float, x: Float, y: Float, u: Float): Boolean {
        val reach = (9 * u).toInt()
        var white = 0
        for (dy in -reach..reach) for (dx in -reach..reach) if (isWhite(f.at((x + dx).toInt(), (y + dy).toInt()), light)) white++
        return white > 0.08f * (2 * reach + 1) * (2 * reach + 1)
    }

    // --- Squares ---

    /** A white box with the color of the owner covers the price. */
    private fun findOwner(f: Frame, g: BankrollGrid, square: Int, colors: IntArray): Int {
        val group = Bankroll.squares[square].group
        val free = (if (group < 0) PUBLIC else light[group]).dimmed(g.light)
        val votes = IntArray(colors.size)
        var none = 0
        // Its corners: the amount is in the middle, and pawns stand a bit lower.
        for (box in listOf(g.part(square, 12f, 6f, 22f, 15f), g.part(square, 64f, 6f, 73f, 15f))) {
            for (y in box.top until box.bottom) for (x in box.left until box.right) {
                val c = f.at(x, y)
                val nearest = colors.indices.minByOrNull { distance(c, colors[it]) }!!
                val far = distance(c, colors[nearest])
                if (distance(c, free) <= far) { if (distance(c, free) < 60) none++ } else if (far < 60) votes[nearest]++
            }
        }
        val best = votes.indices.maxByOrNull { votes[it] }!!
        val all = 2 * 90 * g.unit * g.unit
        return if (votes[best] > 2 * none && votes[best] > 0.2f * all) best else if (none > 2 * votes[best] && none > 0.2f * all) -1 else BankrollSight.HIDDEN
    }

    private fun distance(a: Int, b: Int) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    private fun readRent(f: Frame, g: BankrollGrid, square: Int, owner: Int): Int {
        // In a video the white letters take a bit of the color around them, and are still as light.
        val ground = lightness(owner)
        val box = g.part(square, 12f, 5f, 73f, 29f)
        return NumberReader.read(f, box, RENT_DIGIT * g.unit, OpenSans.BOLD) {
            ((lightness(it) - ground) / (255 * g.light - ground)).coerceIn(0f, 1f)
        }.firstOrNull { it.isMoney }?.value ?: 0
    }

    /** "$3,000 patrimoine pour gagner." in green and white, then "Tours restants : 30". */
    private fun readHeader(f: Frame, g: BankrollGrid): Pair<Int, Int> {
        val u = g.unit
        val zone = Area(0, 0, (650 * u).toInt(), (g.top - 100 * u).toInt())
        val goal = readGreen(f, g, zone).firstOrNull() ?: return 0 to 0
        // The number ends the line.
        val top = goal.area.bottom + (8 * u).toInt()
        val bottom = goal.area.bottom + (58 * u).toInt()
        // Its thin letters are not fully white in a video.
        for (light in THIN_WHITES.map { it * g.light }) {
            val end = (zone.right - 1 downTo 0).firstOrNull { x -> (top until bottom).any { whiteInk(f.at(x, it), light) > 0.6f } } ?: continue
            val line = Area(end - (70 * u).toInt(), top, end + 4, bottom)
            val turns = NumberReader.read(f, line, TURNS_DIGIT * u, OpenSans.REGULAR) { whiteInk(it, light) }.lastOrNull() ?: continue
            // A digit before or after it that was not recognized would change it.
            val before = turns.area.run { (top until bottom).any { y -> (2..(9 * u).toInt()).any { whiteInk(f.at(left - it, y), light) > 0.3f } } }
            if (!before && turns.area.right > end - 4 * u) return goal.value to turns.value
        }
        return goal.value to 0
    }

    // --- The card of a city ---

    private fun readOffer(f: Frame, g: BankrollGrid, buttons: BankrollButtons, at: Int, owner: IntArray): BankrollOffer? {
        val buy = buttons.buy ?: return null
        val pass = buttons.pass ?: return null
        val u = g.unit
        // The color of the title, away from the letters.
        val title = f.at((pass.left + 6 * u).toInt(), (g.top + 125 * u).toInt())
        val group = dark.indices.minByOrNull { distance(title, dark[it]) }!!.takeIf { distance(title, dark[it]) < 40 } ?: -1
        val amounts = (0..2).map { cardNumber(f, g, 142f + 142 * it, 215f, 142, 50f, VALUE_DIGIT, 200) }
        val extras = (0..2).map { cardNumber(f, g, 142f + 142 * it, 270f, 142, 40f, EXTRA_DIGIT, 80) }
        // In some languages this line is wider than the card, which cuts the last digit.
        val isCut = (0 until 36).any { y -> f.at((147 * u).toInt(), (g.top + (472 + y) * u).toInt()).let { maxOf(it.red, it.green, it.blue) < 120 } }
        val building = cardNumber(f, g, 450f, 462f, 119, 50f, VALUE_DIGIT, 200)?.let { if (isCut) it * 10 else it }
        val price = amounts[0]
        // The card of a city that somebody has looks the same.
        fun fits(i: Int) = owner[i] < 0 && Bankroll.squares[i].run {
            isForSale && this.group == group && (price == null || this.price == price || kind == Bankroll.Kind.PUBLIC)
        }
        val square = (if (at >= 0) at.takeIf(::fits) else owner.indices.filter(::fits).singleOrNull()) ?: return null
        val card = if (price != null && amounts[1] != null && building != null && extras.all { it != null }) {
            BankrollFacts.Card(price, amounts[1]!!, building, extras.map { it!! })
        } else null
        return BankrollOffer(square, card, buy, pass)
    }

    /** The last amount written in a part of the card, in dark letters on white. */
    private fun cardNumber(f: Frame, g: BankrollGrid, x: Float, y: Float, width: Int, height: Float, digit: Float, contrast: Int): Int? {
        val u = g.unit
        val area = Area((x * u).toInt(), (g.top + y * u).toInt(), ((x + width) * u).toInt(), (g.top + (y + height) * u).toInt())
        return NumberReader.read(f, area, digit * u, OpenSans.BOLD) {
            ((255 - maxOf(it.red, it.green, it.blue)) / contrast.toFloat()).coerceIn(0f, 1f)
        }.lastOrNull { it.isMoney }?.value
    }

    /** Cities that must be recognized: pawns or animations can hide some. */
    private const val ENOUGH = 16
    private val PUBLIC = argb(240, 250, 252)
    private val BLUE = argb(22, 135, 239)
    private val GREY = argb(159, 179, 188)

    private const val CASH_DIGIT = 21f
    private const val TURNS_DIGIT = 21f
    private val THIN_WHITES = floatArrayOf(1f, 0.88f, 0.76f)
    private const val RENT_DIGIT = 15f
    private const val VALUE_DIGIT = 25f
    private const val EXTRA_DIGIT = 18f

    private const val RING = 16
    private val COS = FloatArray(RING) { cos(2 * PI * it / RING).toFloat() }
    private val SIN = FloatArray(RING) { sin(2 * PI * it / RING).toFloat() }
    /** Distances from the middle of a pawn. */
    private val DISK_RINGS = floatArrayOf(4f, 8f, 12f)
    private val DISK_EDGE = floatArrayOf(12f)
    private val WHITE_RINGS = floatArrayOf(19.5f, 22.5f)
    /** They get smaller to share a square. */
    private val PAWN_SIZES = floatArrayOf(1f, 0.57f)
}
