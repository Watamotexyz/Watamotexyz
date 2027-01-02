package com.watamote.plato

import android.graphics.RectF
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.SpellAdvice
import com.watamote.plato.core.SpellDetector
import com.watamote.plato.core.SpellGrid
import com.watamote.plato.core.SpellKeyboard
import com.watamote.plato.core.SpellLanguage
import com.watamote.plato.core.SpellLayout
import com.watamote.plato.core.SpellSolver
import com.watamote.plato.core.SpellWords
import com.watamote.plato.core.WordLanguage
import kotlin.math.roundToInt

/** Spelldown: which grid to touch, what to write in it, then the keys one after the other. */
class SpellGame(host: Host) : Game(host) {
    override val kind = GameKind.SPELLDOWN

    /** Where the grids are in the frame. */
    private var layout: SpellLayout? = null
    /** The cells at the last look: they are read once nothing changes any more. */
    private var cells: List<Int>? = null
    private var grids: List<SpellGrid> = emptyList()
    private var lead = 0
    private var troubleSince = 0L
    private var rollingSince = 0L

    private var language: SpellLanguage? = null
    /** From the best one to the worst one; the first ones may have been skipped. */
    private var advices: List<SpellAdvice> = emptyList()
    private var chosen = 0
    private val presence = Presence()

    /** What is on screen while the word is being written. */
    private var guesses: List<Int> = emptyList()
    private var selected = -1
    private var keyboard: SpellKeyboard? = null
    private var typed = ""
    private var keysSince = 0L
    private var hasLookedUnder = false
    /** When the letters of the whole word went away, or 0. */
    private var erasedAt = 0L

    /** How many guesses there were just after mine, and when: then it is the turn of the other player, whatever the header still says. */
    private var countAfterMine = -1
    private var playedAt = 0L

    private val advice get() = advices.getOrNull(chosen)

    /** With the keys, once they are there. */
    override val area get() = layout?.let { Area(0, (it.top - 32).toInt(), Frame.WORK_WIDTH, (it.bottom + if (selected < 0) 12 else KEYS).toInt()) }

    override fun warmUp() {
        SpellSolver.of(host.options.lastSpellLanguage).warmUp()
    }

    override fun placeForText(frame: Frame) = SpellDetector.find(frame, layout)?.let(::textY)

    /** Between the grids and the line that says to touch one of them. */
    private fun textY(layout: SpellLayout) = layout.bottom + 104

    override fun look(sight: Sight, asked: Boolean): Look {
        if (sight.turn == null && !asked) return leave()
        val frame = sight.frame ?: return leave()
        val found = SpellDetector.find(frame, layout) ?: return leave()
        layout = found
        if (!asked && sight.time - playedAt < LATE_MS && SpellDetector.guesses(frame, found).sum() == countAfterMine) return Look.MOVING
        val now = SpellDetector.look(frame, found)
        if (now != cells) {
            cells = now
            return Look.MOVING
        }
        val top = (found.top - SCORES).toInt().coerceAtLeast(0)
        val sharp = sight.sharp(Area(0, top, frame.width, minOf(frame.height, found.bottom.toInt() + 6))) ?: return Look.MOVING
        val large = found.from(top).scaled(host.scale)
        val read = SpellDetector.read(sharp, large, language?.let { SpellWords.of(it) })
        if (read.any { !it.isReady && !it.isClosed }) {
            if (troubleSince == 0L) troubleSince = sight.time
            else if (sight.time - troubleSince > TROUBLE_MS) {
                troubleSince = Long.MAX_VALUE
                host.message("Je n'arrive pas à lire les lettres", textY(found))
            }
            return Look.MOVING
        }
        troubleSince = 0
        if (read.all { it.isClosed }) return Look.ABSENT
        grids = read
        val scores = SpellDetector.scores(sharp, large)
        if (scores == null) {
            // They roll for a moment after a guess.
            if (rollingSince == 0L) rollingSince = sight.time
            if (sight.time - rollingSince < ROLLING_MS) return Look.MOVING
        } else rollingSince = 0
        lead = scores?.let { (mine, theirs) -> mine - theirs } ?: 0
        guesses = SpellDetector.guesses(frame, found)
        selected = SpellDetector.selected(frame, found)
        keyboard = if (selected < 0) null else keyboard(sight, frame, found) ?: keyboard
        return Look.READY
    }

    private fun leave(): Look {
        layout = null
        cells = null
        troubleSince = 0
        rollingSince = 0
        hasLookedUnder = false
        return Look.ABSENT
    }

    private fun keyboard(sight: Sight, frame: Frame, layout: SpellLayout): SpellKeyboard? {
        val top = (layout.bottom + SpellLayout.BELOW_GRIDS).toInt()
        if (top >= frame.height) return null
        return sight.sharp(Area(0, top, frame.width, frame.height))?.let { SpellDetector.keyboard(it, host.scale) }?.below((top * host.scale).roundToInt())
    }

    override fun think(asked: Boolean) {
        val rows = grids.map { it.rows }
        val now = SpellSolver.language(rows, keyboard, preferred())
        language = now
        host.options.lastSpellLanguage = now
        advices = SpellSolver.of(now).advise(rows, lead, host.options.refusedWords(now))
        chosen = 0
        typed = ""
        erasedAt = 0
        if (advices.isEmpty()) return host.rest()
        host.present(this) {
            presence.start()
            draw()
        }
    }

    /** The language chosen for the other word game helps, when nothing on the screen tells. */
    private fun preferred() = when (host.options.wordLanguage) {
        WordLanguage.FRENCH -> SpellLanguage.FRENCH
        WordLanguage.ENGLISH -> SpellLanguage.ENGLISH
        null -> host.options.lastSpellLanguage
    }

    private fun draw() {
        val at = layout ?: return
        val now = advice ?: return
        val isWriting = selected == now.grid
        val left = if (now.word.startsWith(typed)) now.word.drop(typed.length) else ""
        val keys = keyboard?.takeIf { isWriting }
        val target = rect(at.scaled(host.scale).panel(now.grid)).apply { inset(-AROUND * host.scale, -AROUND * host.scale) }
        val hint = "${PLACES[now.grid]} · environ ${now.points.roundToInt()} points" +
            (if (now.chance >= 0.995f) " · c'est le mot" else if (now.chance >= 0.01f) " · ${(100 * now.chance).roundToInt()} % d'être le mot" else "")
        val content = OverlayContent(
            title = when {
                isWriting && typed.isNotEmpty() && !now.word.startsWith(typed) -> "${now.word} : efface d'abord"
                isWriting && left.isEmpty() -> "${now.word} : OK"
                else -> now.word
            },
            // Under the grids there is the keyboard, and there is little room above them.
            subtitle = if (selected < 0) hint else null,
            textY = (if (selected < 0) textY(at) else at.top - ABOVE) * host.scale,
            good = now.ahead >= 0,
            spell = SpellDrawing(
                grid = if (isWriting) null else target,
                keys = if (keys == null) emptyList() else if (left.isEmpty()) listOfNotNull(keys.ok).map(::rect) else if (typed + left != now.word) emptyList()
                else left.mapNotNull { keys.keys[it] }.map(::rect),
                first = typed.length + 1
            ),
            notes = if (host.debug) notes(now) else emptyList()
        )
        host.ui { show(content) }
    }

    private fun rect(a: Area) = RectF(a.left.toFloat(), a.top.toFloat(), a.right.toFloat(), a.bottom.toFloat())

    /** What was read, to check it. */
    private fun notes(now: SpellAdvice) = grids.map { grid -> grid.rows.joinToString(" ") { it.toString() }.ifEmpty { "–" } } +
        "$language · avance $lead, ${now.ahead.roundToInt()} à la fin · ${host.timing}"

    override fun follow(sight: Sight) {
        val at = layout ?: return done()
        if (sight.turn == null) return done()
        val frame = sight.frame ?: return
        val isThere = SpellDetector.find(frame, at) === at
        if (presence.isGone(isThere, sight.time)) return done()
        if (!isThere) return
        // I played: there is a new mark next to a row.
        val count = SpellDetector.guesses(frame, at)
        if (count != guesses) {
            countAfterMine = guesses.sum() + 1
            playedAt = sight.time
            return done()
        }
        val now = SpellDetector.selected(frame, at)
        var hasChanged = now != selected
        selected = now
        if (now < 0) keyboard = null
        else if (keyboard == null) {
            // Our text may still hide a part of it.
            keyboard = keyboard(sight, frame, at)
            val seen = keyboard ?: return waitForKeys(sight.time, hasChanged)
            hasChanged = true
            // It tells the language before the first word.
            if (SpellSolver.language(grids.map { it.rows }, seen, preferred()) != language) return host.recompute()
        }
        val before = typed
        typed = if (now < 0 || guesses[now] >= SpellLayout.ROWS) "" else typed(sight, at, now)
        // The word was sent: when nothing comes out of it, the game does not know it.
        if (typed.isNotEmpty() || now != advice?.grid) erasedAt = 0
        else if (before == advice?.word) erasedAt = sight.time
        else if (erasedAt != 0L && sight.time - erasedAt > REFUSED_MS) return refused()
        if (hasChanged || typed != before) draw()
    }

    private fun waitForKeys(time: Long, hasChanged: Boolean) {
        if (hasChanged) {
            keysSince = time
            draw()
        } else if (!hasLookedUnder && time - keysSince > KEYS_MS) {
            // Our button may hide one: this looks again without it.
            hasLookedUnder = true
            host.recompute()
        }
    }

    private fun typed(sight: Sight, at: SpellLayout, grid: Int): String {
        val cell = at.cell(grid, guesses[grid], 0)
        val sharp = sight.sharp(Area(0, cell.top - 4, Frame.WORK_WIDTH, cell.bottom + 4)) ?: return typed
        return SpellDetector.typed(sharp, at.from(cell.top - 4).scaled(host.scale), grid, guesses[grid])
    }

    /** This word is not shown again in the next games either. */
    private fun refused() {
        val word = advice?.word ?: return
        language?.let { host.options.refuseWord(it, word) }
        next()
    }

    override val canSkip get() = chosen + 1 < advices.size

    /** When the word is written and the player wants another one, the game does not want it. */
    override fun skip() = if (typed.isNotEmpty() && typed == advice?.word) refused() else next()

    private fun next() {
        erasedAt = 0
        if (!canSkip) return done()
        chosen++
        draw()
    }

    private fun done() {
        cells = null
        advices = emptyList()
        keyboard = null
        selected = -1
        host.reset()
    }

    private companion object {
        val PLACES = listOf("en haut à gauche", "en haut à droite", "en bas à gauche", "en bas à droite")
        const val TROUBLE_MS = 4000L
        const val ROLLING_MS = 1500L
        const val KEYS_MS = 800L
        /** From the last row of the grids to the end of the keyboard. */
        const val KEYS = 152
        /** Longer than what the game needs to show the colors, or that my turn is over. */
        const val REFUSED_MS = 1500L
        /** How long the header can take to say that my turn is over. */
        const val LATE_MS = 4000L
        /** From the first row of the grids up to the scores. */
        const val SCORES = 146f
        /** Our frame must not hide the marks that tell who made a guess. */
        const val AROUND = 3.5f
        /** From the first row of the grids to the middle of the text over them. */
        const val ABOVE = 52f
    }
}
