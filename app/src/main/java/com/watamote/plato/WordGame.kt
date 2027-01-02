package com.watamote.plato

import com.watamote.plato.core.Area
import com.watamote.plato.core.FoundWord
import com.watamote.plato.core.Frame
import com.watamote.plato.core.WordBoard
import com.watamote.plato.core.WordDetector
import com.watamote.plato.core.WordDictionary
import com.watamote.plato.core.WordGrid
import com.watamote.plato.core.WordLanguage
import com.watamote.plato.core.WordMemory
import com.watamote.plato.core.WordSolver
import com.watamote.plato.core.WordTrace

/** Wordbox, "boîte à mots": shows a word to draw with the finger, then the next one as soon as it is drawn. */
class WordGame(host: Host) : Game(host) {
    override val kind = GameKind.WORDS

    /** Where the letters are in the frame. */
    private var grid: WordGrid? = null
    private var searchedAt = 0L
    /** The tiles at the first look: they are read once nothing moves anymore. */
    private var tiles: WordDetector.Look? = null
    private var board: WordBoard? = null
    private var troubleSince = 0L

    private var solver: WordSolver? = null
    private var solverLanguage: WordLanguage? = null
    /** What was played in this round must not come back, whatever happens. */
    private val memory = WordMemory()
    /** The word on screen, and the one that was played before. */
    private var word: FoundWord? = null
    private var last: FoundWord? = null
    private var trace = WordTrace(4)
    /** Tiles that were lit at the last look, and since when something else is over the letters, or 0. */
    private var lit: List<Int> = emptyList()
    private var coveredSince = 0L
    private val tracer = Tracer(host)

    override val pace = 25L

    override val area get() = grid?.let { Area(0, top(it), Frame.WORK_WIDTH, bottom(it)) }

    private fun top(grid: WordGrid) = (grid.top - grid.pitch / 2).toInt()
    private fun bottom(grid: WordGrid) = (grid.top + (grid.columns - 0.5f) * grid.pitch).toInt()

    /** Under the time that is left: nothing is there, and the text does not have to leave while a word is drawn. */
    private fun textY(grid: WordGrid) = grid.top + (grid.columns - 1) * grid.pitch / 2 + TEXT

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
        // The same letters again, but for one or two: the first time was right, unless the user does not agree.
        if (board == null || memory.isNew(read) || asked && read.tiles != board?.tiles) {
            solver = null
            last = null
            memory.start(read)
            board = read
        }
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
        if (solver == null || asked || language != solverLanguage) solver = WordSolver(all, WordDictionary.of(language), memory.words)
        solverLanguage = language
        trace = WordTrace(all.columns)
        lit = emptyList()
        coveredSince = 0
        tracer.start(asked)
        host.present(this, needsTurn = false) { next() }
    }

    /** Shows another word. */
    private fun next() {
        word = solver?.next(last, host.options.wordLength)
        draw()
    }

    private fun draw() {
        val g = grid ?: return
        val all = solver ?: return
        val now = word
        val left = all.words.size
        val hint = when (now) {
            null -> "Il n'y a plus rien à trouver"
            else -> "+${now.points} point${if (now.points > 1) "s" else ""}" + (if (now.isSure) "" else " (mot rare)") + " · encore ${left - 1}"
        }
        val language = if ((host.options.wordLanguage ?: board?.language ?: host.options.lastWordLanguage) == WordLanguage.FRENCH) "français" else "anglais"
        val content = OverlayContent(
            title = now?.text ?: "Tous les mots sont faits !", subtitle = listOfNotNull(hint, tracer.news).joinToString("\n"), textY = textY(g) * host.scale,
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
        val now = WordDetector.lit(frame, here, look)
        val changed = WordDetector.changed(frame, here, look, now)
        // The finger lights the tiles one after the other: more at once is another screen.
        val path = word?.path.orEmpty()
        // The word that is being drawn can come faster than that.
        val sudden = if (tracer.isBusy) now.count { it !in path && it !in lit } > 2 else now.size - lit.size > SUDDEN
        val isOther = sudden && now.size > g.size / 2
        if (isOther || changed > 2) {
            if (coveredSince == 0L) coveredSince = sight.time
            // A few letters behind points or a message: the advice stays, they will be back.
            val wait = if (isOther || changed + now.size > g.size / 2) GONE_MS else COVERED_MS
            if (sight.time - coveredSince > wait) done()
            return
        }
        coveredSince = 0
        lit = now
        if (tracer.isOn || tracer.isBusy) return traceAlone(g, sight.time)
        val asked = word
        when (trace.see(now, asked?.path, sight.time)) {
            null -> Unit
            WordTrace.End.PLAYED, WordTrace.End.ALMOST -> if (asked != null) {
                solver?.remove(asked)
                memory.add(asked.text)
                next(asked)
            }
            WordTrace.End.OTHER -> {
                val drawn = solver?.drawn(trace.last).orEmpty()
                if (drawn.isEmpty()) return
                for (w in drawn) {
                    solver?.remove(w)
                    memory.add(w.text)
                }
                if (asked in drawn) next(asked) else draw()
            }
        }
    }

    private fun traceAlone(g: WordGrid, time: Long) {
        val asked = word ?: return
        when (tracer.see(lit, asked.path, time)) {
            null -> Unit
            Tracer.End.DONE -> {
                solver?.remove(asked)
                memory.add(asked.text)
                next(asked)
            }
            Tracer.End.CHANGED -> {
                trace = WordTrace(g.columns)
                draw()
            }
        }
        val now = word ?: return
        if (tracer.isReady(lit, time)) tracer.play(now.path.map { screen(g.center(it)) }, g.radius * host.scale, lit)
    }

    /** Shows the next word. @param after what was just played */
    private fun next(after: FoundWord?) {
        last = after
        next()
    }

    override val canSkip get() = word != null

    override fun skip() {
        val now = word ?: return
        solver?.postpone(now)
        next(now)
    }

    private fun done() {
        word = null
        tiles = null
        host.reset()
    }

    private companion object {
        const val SEARCH_MS = 300L
        const val TROUBLE_MS = 4000L
        /** Another round, or its end. */
        const val GONE_MS = 250L
        const val COVERED_MS = 2500L
        const val SUDDEN = 5
        /** Rows of the frame under the grid, up to the text that tells the language. */
        const val LABEL = 34
        /** From the text to the middle of the grid. */
        const val TEXT = 285f
    }
}
