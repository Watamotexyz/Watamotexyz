package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A card on the screen.
 * @param left of the card with its white border, in pixels of the image
 * @param isLit not darkened: it can be played
 */
class OchoSeen(val card: Int, val left: Float, val top: Float, val isLit: Boolean) {
    /** Where the eye looks for it: the symbol in its corner. */
    override fun toString() = Ocho.name(card) + if (isLit) "*" else ""
}

/** Another player: how many cards they have, and where that is written. */
class OchoOther(val cards: Int, val at: Pt)

/**
 * What is on the table.
 * @param unit pixels of the image for one of the screens that were measured, which are 720 pixels wide
 * @param top of the pile
 * @param others in the order of the clock, starting at my left
 * @param isClockwise null when the arrows are not clear
 */
class OchoSight(
    val unit: Float, val top: OchoSeen, val hand: List<OchoSeen>, val others: List<OchoOther>, val isClockwise: Boolean?
) {
    val playable get() = hand.filter { it.isLit }

    fun isLike(o: OchoSight) = top.card == o.top.card && hand.size == o.hand.size && others.size == o.others.size &&
        hand.indices.all { hand[it].card == o.hand[it].card && hand[it].isLit == o.hand[it].isLit } &&
        others.indices.all { others[it].cards == o.others[it].cards }
}

/** Where the pile is in an image, and whether the game says that it is my turn. */
data class OchoTable(val left: Float, val top: Float, val isMyTurn: Boolean) {
    fun scaled(by: Float) = OchoTable(left * by, top * by, isMyTurn)
}

/** Reads a game of Ocho. */
object OchoDetector {
    /** Of a card with its border, when the screen is 720 pixels wide. */
    const val WIDTH = 180f
    const val HEIGHT = 245f
    const val CORNER = 14f
    /** From the left of the pile to the one of the cards to draw, and their size. */
    private val DECK = Area(-158, 32, -22, 214)
    /** What is inside the white border. */
    private const val BORDER_X = 14f
    private const val BORDER_Y = 15.5f

    /** Where the cards to draw are, next to the pile. */
    fun deck(pile: OchoSeen, unit: Float) = Area(
        (pile.left + DECK.left * unit).roundToInt(), (pile.top + DECK.top * unit).roundToInt(),
        (pile.left + DECK.right * unit).roundToInt(), (pile.top + DECK.bottom * unit).roundToInt()
    )

    /**
     * A quick look at the whole screen, to know whether this is the game.
     * @param f reduced to [Frame.WORK_WIDTH]
     */
    fun find(f: Frame): OchoTable? {
        // The pile is in the middle: a card standing between two white borders.
        val unit = f.width / 720f
        val middle = f.width / 2
        val near = (20 * unit).roundToInt()
        val inner = ((WIDTH / 2 - BORDER_X) * unit).roundToInt()
        var best: OchoTable? = null
        for (shift in -near..near) {
            val left = middle - inner - 3 + shift
            val right = middle + inner + 3 + shift
            var start = f.height / 8
            for (y in start until f.height * 11 / 20) {
                val isBorder = isWhite(f.at(left, y)) && isWhite(f.at(right, y)) && isWhite(f.at(left - 1, y)) && isWhite(f.at(right + 1, y))
                if (isBorder) continue
                val height = (y - start) / unit
                if (height in HEIGHT - 2 * CORNER - 12..HEIGHT + 30 && best == null) {
                    val top = (y + start - HEIGHT * unit) / 2
                    if (isInside(f, middle + shift, (top + HEIGHT * unit / 2).roundToInt(), unit)) {
                        best = OchoTable(middle + shift - WIDTH * unit / 2, top, isMyTurn(f, unit))
                    }
                }
                start = y + 1
            }
        }
        return best
    }

    private fun isWhite(c: Int) = minOf(c.red, c.green, c.blue) > 205

    /** Whether the middle of a card is there: colored next to its borders, and not one flat picture. */
    private fun isInside(f: Frame, x: Int, y: Int, unit: Float): Boolean {
        var colored = 0
        var seen = 0
        for (side in listOf(-1, 1)) for (row in -4..4) {
            seen++
            val c = f.at((x + side * (WIDTH / 2 - BORDER_X - 7) * unit).roundToInt(), (y + row * 22 * unit).roundToInt())
            if (!isNeutral(c) || colorOf(c, 255f) == PURPLE) colored++
        }
        return colored >= seen - 2
    }

    /** "À votre tour" under my cards, which the other games have in the header. */
    private fun isMyTurn(f: Frame, unit: Float): Boolean {
        val x0 = (276 * unit).roundToInt()
        val x1 = (444 * unit).roundToInt()
        val window = (52 * unit).roundToInt()
        val isPill = BooleanArray(f.height)
        var rows = 0
        for (y in f.height - 1 downTo f.height * 3 / 4) {
            var blue = 0
            var text = 0
            for (x in x0..x1) f.at(x, y).let { if (Palette.isTurnPill(it)) blue++ else if (Palette.isPillText(it)) text++ }
            // A card that has this color is between white borders, and the letters leave less of it.
            isPill[y] = (blue > 0.3f * (x1 - x0) || blue > 0.12f * (x1 - x0) && blue + text > 0.85f * (x1 - x0)) &&
                f.at(x0 - (8 * unit).toInt(), y).let { !Palette.isTurnPill(it) && !isWhite(it) } &&
                f.at(x1 + (8 * unit).toInt(), y).let { !Palette.isTurnPill(it) && !isWhite(it) }
            if (isPill[y]) rows++
            if (y + window < f.height && isPill[y + window]) rows--
            if (rows > 0.85f * window) return true
        }
        return false
    }

    /**
     * @param f the same screen with all its pixels
     * @param found in the coordinates of [f]
     * @return null when something is not clear, for instance because a card is moving
     */
    fun read(f: Frame, found: OchoTable): OchoSight? {
        val unit = f.width / 720f
        val others = Parallel.start { others(f, found, unit) }
        val corners = corners(f, unit)
        val pile = corners.filter { abs(it.x - BORDER_X * unit - found.left) < 14 * unit && abs(it.y - BORDER_Y * unit - found.top) < 14 * unit }
            .minByOrNull { abs(it.y - BORDER_Y * unit - found.top) } ?: return null
        val top = identify(f, pile, unit) ?: return null
        val below = found.top + (HEIGHT + 60) * unit
        val hand = corners.filter { it.y > below && it.x + (WIDTH - BORDER_X - 30) * unit < f.width }
            .let { cards -> Parallel.map(cards.size) { identify(f, cards[it], unit) } }.map { it ?: return null }
        if (hand.isEmpty()) return null
        if (others.value.isEmpty()) return null
        return OchoSight(unit, top, hand, others.value, direction(f, found, unit))
    }

    /** Where the colored part of a card starts, with the brightness of its white border. */
    internal class Corner(val x: Int, val y: Int, val white: Float)

    private fun isNeutral(c: Int): Boolean {
        val max = maxOf(c.red, c.green, c.blue)
        return max - minOf(c.red, c.green, c.blue) <= 26 && max >= 105
    }

    /** Finds the cards, even those of which only the left side can be seen. */
    internal fun corners(f: Frame, unit: Float): List<Corner> {
        val w = f.width
        val h = f.height
        val found = ArrayList<Corner>()
        // It is 13 wide, and less when it is blurred.
        val border = (8 * unit).roundToInt()
        val side = (42 * unit).roundToInt()
        val round = (6 * unit).roundToInt()
        // Rows in a row where a border ends at each column, and the column where that started.
        var before = IntArray(w)
        var now = IntArray(w)
        var startBefore = IntArray(w)
        var start = IntArray(w)
        for (y in 0 until h) {
            now.fill(0)
            var white = 0
            for (x in 0 until w - 4) {
                val c = f.pixels[y * w + x]
                if (isNeutral(c)) {
                    white++
                    continue
                }
                if (white >= border && !isNeutral(f.pixels[y * w + x + 3])) {
                    // The colors of a video are spread over two pixels. But the border is straight, below its round corner.
                    var rows = 1
                    start[x] = x
                    for (i in maxOf(0, x - 2)..x + 2) if (before[i] >= rows && abs(startBefore[i] - x) <= 3) {
                        rows = 1 + before[i]
                        start[x] = if (rows <= round) x else startBefore[i]
                    }
                    now[x] = rows
                    if (rows == side) corner(f, x, y - side + 1, unit)?.let { new ->
                        if (found.none { abs(it.x - new.x) < 20 * unit && abs(it.y - new.y) < 20 * unit }) found.add(new)
                    }
                }
                white = 0
            }
            before = now.also { now = before }
            startBefore = start.also { start = startBefore }
        }
        // Row by row.
        val rows = ArrayList<ArrayList<Corner>>()
        for (c in found.sortedBy { it.y }) {
            if (rows.isEmpty() || c.y - rows.last()[0].y > 20 * unit) rows.add(ArrayList())
            rows.last().add(c)
        }
        return rows.flatMap { row -> row.sortedBy { it.x } }
    }

    private fun corner(f: Frame, x: Int, y: Int, unit: Float): Corner? {
        // Its corner is round: the top is a bit higher.
        val column = x + (9 * unit).roundToInt()
        var top = y + (8 * unit).roundToInt()
        while (top > 0 && !isNeutral(f.at(column, top))) top--
        top++
        if (top < y - 14 * unit) return null
        var above = 0
        var along = 0
        val length = (34 * unit).roundToInt()
        for (i in 0 until length) {
            val at = x + (6 * unit).roundToInt() + i
            if (isNeutral(f.at(at, top - (4 * unit).roundToInt())) && isNeutral(f.at(at, top - (8 * unit).roundToInt()))) above++
            if (!isNeutral(f.at(at, top + (3 * unit).roundToInt()))) along++
        }
        if (above < 0.9f * length || along < 0.9f * length) return null
        val whites = (0 until 30).map { f.at(x - (5 * unit).roundToInt(), top + (it * unit).roundToInt()) }.map { maxOf(it.red, it.green, it.blue) }.sorted()
        val white = whites[15].toFloat()
        // What is between two cards has the shape of a corner too.
        val colored = (0 until 30).count { colorOf(f.at(x + (2.5f * unit).roundToInt(), top + ((6 + it) * unit).roundToInt()), white) >= 0 }
        return if (colored > 20) Corner(x, top, white) else null
    }

    private const val PURPLE = 4

    /** The number of an [Ocho.Color], [PURPLE] for the jokers, or -1. */
    private fun colorOf(c: Int, white: Float): Int {
        val bright = maxOf(c.red, c.green, c.blue) / white
        val hue = hue(c)
        val saturation = saturation(c)
        return when {
            hue in 245f..320f && saturation in 0.15f..0.5f && bright < 0.5f -> PURPLE
            // A video changes dark colors more than others.
            hue in 235f..335f && saturation in 0.08f..0.5f && bright < 0.35f -> PURPLE
            // Darker than that, it belongs to another card than the white next to it.
            saturation < 0.5f || bright < 0.6f -> -1
            hue < 20f || hue > 345f -> 0
            hue in 32f..62f -> 1
            hue in 75f..140f -> 2
            hue in 190f..228f -> 3
            else -> -1
        }
    }

    private fun identify(f: Frame, at: Corner, unit: Float): OchoSeen? {
        // Around the symbol: along the top, and along the left side.
        val votes = IntArray(6)
        for (i in 0 until 40) {
            val along = (4 + i * 0.9f) * unit
            for ((dx, dy) in listOf(along to 2.5f * unit, 3f * unit to along)) votes[1 + colorOf(f.at((at.x + dx).roundToInt(), (at.y + dy).roundToInt()), at.white)]++
        }
        val color = votes.indices.maxByOrNull { votes[it] }!! - 1
        if (color < 0 || votes[color + 1] < 54) return null
        val kind = symbol(f, at, unit, color == PURPLE) ?: return null
        val card = if (kind < Ocho.KINDS) Ocho.card(Ocho.Color.entries[color], kind) else kind
        if (kind == EMPTY) return null
        // A special card that has the wrong color was not read well.
        if (kind >= Ocho.EIGHT && (Ocho.colorOf(kind).let { if (it < 0) PURPLE else it }) != color) return null
        return OchoSeen(card, at.x - BORDER_X * unit, at.y - BORDER_Y * unit, at.white > 200)
    }

    private const val EMPTY = 99

    /** The kind of the card, from the symbol in its corner. */
    private fun symbol(f: Frame, at: Corner, unit: Float, isPurple: Boolean): Int? {
        val whites = Whites(f, at, unit)
        val seen = symbolCells(whites, at, unit, 0f, 0f)
        if (seen.max() < 0.35f) return picture(f, at, unit)
        val scores = FloatArray(OchoSymbols.ALL.size) { -1f }
        for (dy in -2..2) for (dx in -2..2) {
            val cells = Ink.normalized(symbolCells(whites, at, unit, dx * unit, dy * unit))
            for (i in scores.indices) scores[i] = maxOf(scores[i], Ink.likeness(cells, OchoSymbols.ALL[i].second))
        }
        val order = scores.indices.filter { (OchoSymbols.ALL[it].first >= Ocho.EIGHT) == isPurple }.sortedByDescending { scores[it] }
        val best = order[0]
        return if (scores[best] > 0.75f && scores[best] - scores[order[1]] > 0.06f) OchoSymbols.ALL[best].first else null
    }

    /** How white each pixel of the corner of a card is, from 0 to 1. */
    internal class Whites(f: Frame, at: Corner, unit: Float) {
        private val x0 = at.x
        private val y0 = at.y - 2
        private val w = ((SYMBOL_X + COLUMNS * CELL + 4) * unit).toInt() + 2
        private val h = ((SYMBOL_Y + ROWS * CELL + 4) * unit).toInt() + 4
        private val all = FloatArray(w * h) { whiteness(f.at(x0 + it % w, y0 + it / w), at.white) }

        fun at(x: Int, y: Int) = all[(y - y0) * w + x - x0]
    }

    /** The same for each of the squares that [OchoSymbols] are made of. */
    internal fun symbolCells(whites: Whites, at: Corner, unit: Float, dx: Float, dy: Float): FloatArray {
        val out = FloatArray(COLUMNS * ROWS)
        val size = CELL * unit
        val steps = maxOf(2, size.roundToInt())
        val xs = IntArray(COLUMNS * steps) { (at.x + dx + SYMBOL_X * unit + (it / steps + (it % steps + 0.5f) / steps) * size).toInt() }
        val ys = IntArray(ROWS * steps) { (at.y + dy + SYMBOL_Y * unit + (it / steps + (it % steps + 0.5f) / steps) * size).toInt() }
        for (row in 0 until ROWS) for (column in 0 until COLUMNS) {
            var sum = 0f
            for (i in 0 until steps) for (j in 0 until steps) sum += whites.at(xs[column * steps + i], ys[row * steps + j])
            out[row * COLUMNS + column] = sum / (steps * steps)
        }
        return out
    }

    private fun whiteness(c: Int, white: Float) = ((minOf(c.red, c.green, c.blue) / white - 0.35f) / 0.6f).coerceIn(0f, 1f)

    /** Which of the cards that have no symbol in the corner it is, from the top left of their picture. */
    private fun picture(f: Frame, at: Corner, unit: Float): Int {
        val c = f.at((at.x + 30 * unit).roundToInt(), (at.y + 20 * unit).roundToInt())
        return when (colorOf(c, at.white)) {
            0 -> Ocho.SKULL
            3 -> Ocho.GHOST
            PURPLE -> {
                // The shield starts higher than the X, next to its middle.
                var white = 0
                for (y in 36..48) for (x in 30..52) if (whiteness(f.at((at.x + x * unit).roundToInt(), (at.y + y * unit).roundToInt()), at.white) > 0.5f) white++
                if (white > 25) Ocho.SHIELD else Ocho.XRAY
            }
            else -> EMPTY
        }
    }

    /** The numbers of cards of the other players, in pale yellow next to them. */
    private fun others(f: Frame, table: OchoTable, unit: Float): List<OchoOther> {
        val area = Area(0, 0, f.width, (table.top + (HEIGHT + 260) * unit).roundToInt())
        val center = Pt(table.left + WIDTH / 2 * unit, table.top + HEIGHT / 2 * unit)
        return NumberReader.read(f, area, 28 * unit, OpenSans.BOLD) { paleYellow(it) }
            .filter { it.value in 1..60 && !it.isMoney }
            .map { OchoOther(it.value, Pt((it.area.left + it.area.right) / 2f, (it.area.top + it.area.bottom) / 2f)) }
            .sortedBy { o ->
                // From the bottom, in the order of the clock.
                val angle = Math.toDegrees(kotlin.math.atan2((o.at.x - center.x).toDouble(), (center.y - o.at.y).toDouble()))
                (angle + 180) % 360
            }
    }

    private fun paleYellow(c: Int): Float {
        // Most of the screen is not.
        if (c.green <= 44 || c.red < c.green - 24 || c.red < c.blue) return 0f
        val light = (c.green - 44) / (238f - 44)
        // The edges of thin letters have less color in a video.
        val isPale = c.red >= c.green - 6 - 18 * light && c.red - c.blue in (22 * light).toInt()..(90 * light + 14).toInt()
        return if (isPale) light.coerceIn(0f, 1f) else 0f
    }

    /** The two arrows around the pile: their heads are thicker than the rest. */
    private fun direction(f: Frame, table: OchoTable, unit: Float): Boolean? {
        val votes = ARROWS.map { (x, y) ->
            val w = (100 * unit).roundToInt()
            val h = (124 * unit).roundToInt()
            val left = (table.left + x * unit).roundToInt()
            val top = (table.top + y * unit).roundToInt()
            val gray = BooleanArray(w * h) { i -> f.at(left + i % w, top + i / w).let { it.near(0x5F, 0x6C, 0x72, 40) && it.red > 70 } }
            val blob = Grid.blobs(gray, w, h, (1000 * unit * unit).toInt()).maxByOrNull { it.area } ?: return@map 0
            val own = BooleanArray(w * h).also { m -> for (i in blob.pixels) m[i] = true }
            // The widest disk that fits is in the head.
            val thick = ((20 * unit).roundToInt() downTo (8 * unit).roundToInt()).firstNotNullOfOrNull { radius ->
                Grid.blobs(Grid.erode(own, w, h, radius), w, h).maxByOrNull { it.area }
            } ?: return@map 0
            // At the top right for the arrow on the left, at the bottom left for the other one.
            val isFirst = x < 0
            val aside = (thick.center.x - (blob.minX + blob.maxX) / 2f) * if (isFirst) 1 else -1
            if (abs(aside) < 4 * unit) 0 else if (aside > 0) 1 else -1
        }
        return if (votes.any { it > 0 } && votes.none { it < 0 }) true else if (votes.any { it < 0 } && votes.none { it > 0 }) false else null
    }

    /** From the pile to the corner of each area that has an arrow. */
    private val ARROWS = listOf(-105 to -97, 187 to 218)

    private const val COLUMNS = 20
    private const val ROWS = 18
    private const val CELL = 2.5f
    /** From the corner of the colored part. */
    private const val SYMBOL_X = 4f
    private const val SYMBOL_Y = 2.5f
}
