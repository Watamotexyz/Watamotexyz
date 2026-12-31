package com.watamote.plato

import android.graphics.PointF
import android.os.SystemClock
import com.watamote.plato.core.Area
import com.watamote.plato.core.FoundWord
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Pt
import com.watamote.plato.core.WordBoard
import com.watamote.plato.core.WordDetector
import com.watamote.plato.core.WordDictionary
import com.watamote.plato.core.WordGrid
import com.watamote.plato.core.WordLanguage
import com.watamote.plato.core.WordSolver
import kotlin.math.hypot

/** Wordbox, "boîte à mots": shows a word to draw with the finger, then the next one as soon as it is drawn. */
class WordGame(host: Host) : Game(host) {
    /** Where the letters are in the frame. */
    private var grid: WordGrid? = null
    private var searchedAt = 0L
    /** The tiles at the first look: they are read once nothing moves anymore. */
    private var tiles: WordDetector.Look? = null
    private var board: WordBoard? = null
    private var troubleSince = 0L

    private var solver: WordSolver? = null
    /** The word on screen, and the one that was played before. */
    private var word: FoundWord? = null
    private var last: FoundWord? = null
    /** Tiles that the finger went through, in order. */
    private val trace = ArrayList<Int>()
    /** Those of the previous word, as long as the game shows them. */
    private val old = HashSet<Int>()
    private var misses = 0

    // When we play alone
    private var playAt = 0L
    private var tries = 0
    private var failures = 0
    private var tileMillis = TILE_MS

    override val pace = 35L

    override val area get() = grid?.let { Area(0, top(it), Frame.WORK_WIDTH, bottom(it)) }

    private fun top(grid: WordGrid) = (grid.top - grid.pitch / 2).toInt()
    private fun bottom(grid: WordGrid) = (grid.top + (grid.columns - 0.5f) * grid.pitch).toInt()

    /** Over the place where the game writes the word that is being drawn. */
    private fun textY(grid: WordGrid) = grid.top + (grid.columns - 1) * grid.pitch / 2 - TEXT

    override fun warmUp() = WordLanguage.entries.forEach { WordDictionary.of(it) }

    override fun placeForText(frame: Frame) = WordDetector.find(frame, grid)?.let(::textY)

    override fun look(sight: Sight, asked: Boolean): Look {
        // The other games say in the header whose turn it is.
        if (sight.turn != null) return leave()
        if (grid == null && !asked && sight.time - searchedAt < SEARCH_MS) return Look.ABSENT
        searchedAt = sight.time
        val frame = sight.frame ?: return leave()
        val found = WordDetector.find(frame, grid) ?: return leave()
        val before = tiles
        if (grid !== found || before == null || !WordDetector.isSame(frame, found, before)) {
            grid = found
            tiles = WordDetector.look(frame, found)
            return Look.MOVING
        }
        val top = top(found)
        val sharp = sight.sharp(Area(0, top, frame.width, minOf(frame.height, bottom(found) + LABEL))) ?: return Look.MOVING
        val read = WordDetector.read(sharp, found.from(0, top).scaled(host.scale))
        if (read == null) {
            tiles = null
            if (troubleSince == 0L) troubleSince = sight.time
            else if (sight.time - troubleSince > TROUBLE_MS) {
                troubleSince = Long.MAX_VALUE
                host.message("Je n'arrive pas à lire les lettres", textY(found))
            }
            return Look.MOVING
        }
        troubleSince = 0
        // The same letters again: the words that were found already still are.
        if (read.tiles != board?.tiles) {
            solver = null
            last = null
        }
        board = read
        return Look.READY
    }

    private fun leave(): Look {
        grid = null
        tiles = null
        troubleSince = 0
        return Look.ABSENT
    }

    override fun think(asked: Boolean) {
        val all = board ?: return host.rest()
        val language = host.options.wordLanguage ?: all.language ?: host.options.lastWordLanguage
        host.options.lastWordLanguage = language
        if (solver == null || asked) solver = WordSolver(all, WordDictionary.of(language))
        failures = 0
        trace.clear()
        old.clear()
        misses = 0
        host.present(this, needsTurn = false) { next(PAUSE_MS) }
    }

    /** Shows another word. */
    private fun next(pause: Long) {
        word = solver?.next(last)
        tries = 0
        playAt = SystemClock.uptimeMillis() + pause
        draw()
    }

    private val isAlone get() = host.options.playsAlone && trouble == null && failures < MAX_FAILURES
    private val trouble get() = Hand.trouble(host.context, host.options)
    /** The last one that was shown. */
    private var shownTrouble: String? = null

    private fun draw() {
        val g = grid ?: return
        val all = solver ?: return
        val now = word
        val left = all.words.size
        val trouble = trouble
        shownTrouble = trouble
        val hint = when {
            now == null -> "Il n'y a plus rien à trouver"
            trouble != null -> trouble
            host.options.playsAlone && !isAlone -> "Je n'arrive pas à tracer : à toi de jouer"
            else -> "+${now.points} point${if (now.points > 1) "s" else ""}" + (if (now.isSure) "" else " (mot rare)") + " · encore ${left - 1}"
        }
        val language = if ((host.options.wordLanguage ?: board?.language ?: host.options.lastWordLanguage) == WordLanguage.FRENCH) "français" else "anglais"
        val content = OverlayContent(
            title = (now?.text ?: "Tous les mots sont faits !").takeIf { trace.isEmpty() }, subtitle = hint, textY = textY(g) * host.scale,
            good = now != null && now.points >= 10,
            word = now?.let { WordDrawing(it.path.map { tile -> screen(g.center(tile)) }, g.radius * host.scale) },
            notes = if (host.debug) notes(all, language) else emptyList()
        )
        host.ui { show(content) }
    }

    /** What was read, to check it. */
    private fun notes(all: WordSolver, language: String): List<String> {
        val read = board ?: return emptyList()
        return listOf(
            read.tiles.chunked(read.columns).joinToString(" / ") { it.joinToString("") },
            "Mots en $language, ${read.minLetters} lettres ou plus · bonus : ${read.tiles.getOrNull(read.bonus) ?: "aucun"} · ${all.words.size} mots · ${host.timing}"
        )
    }

    override fun follow(sight: Sight) {
        val g = grid ?: return done()
        val look = tiles ?: return done()
        val top = top(g)
        val frame = host.grab(Area(0, top, Frame.WORK_WIDTH, bottom(g))) ?: return
        val here = g.from(0, top)
        if (!WordDetector.isSame(frame, here, look)) {
            if (++misses >= MISSES) done()
            return
        }
        misses = 0
        val lit = WordDetector.lit(frame, here, look)
        old.retainAll(lit.toSet())
        val touched = lit - old
        val wasEmpty = trace.isEmpty()
        if (touched.isEmpty()) {
            if (!wasEmpty) onReleased()
        } else {
            trace.retainAll(touched.toSet())
            val added = (touched - trace.toSet()).toMutableList()
            while (added.isNotEmpty()) {
                // Several at once: each one touches the one before.
                val from = trace.lastOrNull() ?: word?.path?.firstOrNull { it in added }
                val nearest = if (from == null) added[0] else added.minByOrNull { a -> g.center(a).let { p -> hypot(p.x - g.center(from).x, p.y - g.center(from).y) } }!!
                trace.add(nearest)
                added.remove(nearest)
            }
            val now = word
            if (now != null && trace.size == now.path.size && trace.containsAll(now.path)) return played(now, touched)
            if (wasEmpty) draw()
        }
        if (trouble != shownTrouble) draw()
        // Paused by the phone, it can also come back.
        if (lit.isEmpty() && (isAlone || host.options.playsAlone && Hand.isPaused)) playAlone(g)
    }

    /** The finger went through the whole word: no need to wait to show the next one. */
    private fun played(now: FoundWord, touched: List<Int>) {
        solver?.remove(now)
        last = now
        failures = 0
        old.addAll(touched)
        trace.clear()
        next(PAUSE_MS)
    }

    /** The finger left before the end of the word on screen. */
    private fun onReleased() {
        val now = word
        val drawn = solver?.drawn(trace)
        // The last tile may have been too quick to be seen.
        val almost = now != null && trace.size >= 3 && trace == now.path.dropLast(1)
        val size = trace.size
        trace.clear()
        when {
            almost && now != null -> {
                solver?.remove(now)
                last = now
                next(PAUSE_MS)
            }
            drawn != null -> {
                solver?.remove(drawn)
                last = drawn
                draw()
            }
            else -> {
                // Some games only see the finger from time to time.
                if (isAlone && size > 0) tileMillis = (tileMillis * 3 / 2).coerceAtMost(SLOWEST_TILE_MS)
                playAt = SystemClock.uptimeMillis() + PAUSE_MS
                draw()
            }
        }
    }

    private fun playAlone(g: WordGrid) {
        val now = word ?: return
        val time = SystemClock.uptimeMillis()
        if (time < playAt) return
        if (Hand.isPaused) tries = 0
        if (tries >= MAX_TRIES) {
            failures++
            return postpone()
        }
        tries++
        // Turns around on the last tile, to give us the time to see that it is there.
        val end = g.center(now.path.last())
        val turns = listOf(-1, 1, -1, 1, 0).map { screen(Pt(end.x + it * g.radius * 0.3f, end.y)) }
        val millis = tileMillis * (now.path.size + 1)
        playAt = time + millis + ANSWER_MS
        val path = Gesture.Path(now.path.map { screen(g.center(it)) } + turns, millis)
        host.ui { play(path) }
    }

    /** While we play alone, the button is there to stop that. */
    override val canSkip get() = word != null && !isAlone

    override fun skip() = postpone()

    private fun postpone() {
        val now = word ?: return
        solver?.postpone(now)
        last = now
        trace.clear()
        next(PAUSE_MS)
    }

    private fun done() {
        word = null
        trace.clear()
        old.clear()
        tiles = null
        host.reset()
    }

    override fun choices(): List<MenuView.Item> {
        if (grid == null) return emptyList()
        val now = host.options.wordLanguage
        val (label, after) = when (now) {
            null -> "automatique" to WordLanguage.FRENCH
            WordLanguage.FRENCH -> "français" to WordLanguage.ENGLISH
            WordLanguage.ENGLISH -> "anglais" to null
        }
        return listOf(MenuView.Item("Langue des mots : $label", now != null) {
            host.options.wordLanguage = after
            host.recompute()
        })
    }

    private companion object {
        const val SEARCH_MS = 300L
        const val TROUBLE_MS = 4000L
        const val MISSES = 4
        /** Rows of the frame under the grid, up to the text that tells the language. */
        const val LABEL = 34
        /** From the text to the middle of the grid. */
        const val TEXT = 214f
        // Playing alone
        const val TILE_MS = 80L
        const val SLOWEST_TILE_MS = 270L
        const val PAUSE_MS = 250L
        const val ANSWER_MS = 700L
        const val MAX_TRIES = 3
        const val MAX_FAILURES = 3
    }
}
