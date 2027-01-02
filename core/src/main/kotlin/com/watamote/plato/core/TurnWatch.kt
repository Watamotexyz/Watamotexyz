package com.watamote.plato.core

/** Looks for "À votre tour" again and again: when it is there, it is where it was the last time. */
class TurnWatch(width: Int, height: Int) {
    private val header = SceneDetector.header(width, height)
    /** Where it was, with some room around. */
    private var place: Area? = null
    private var searchedAt = 0L
    private val here = Memo<Turn?>()
    private val anywhere = Memo<Turn?>()

    /**
     * @param time in milliseconds
     * @param grab a part of the frame
     */
    fun find(time: Long, grab: (Area) -> Frame?): Turn? {
        val known = place
        if (known != null) {
            val f = grab(known) ?: return null
            here.of(f) { SceneDetector.detectTurn(f, f.height)?.let { it.copy(y = it.y + known.top) } }?.let { return it }
            // Another game can have it somewhere else.
            if (time - searchedAt < SEARCH_MS) return null
        }
        searchedAt = time
        val f = grab(header) ?: return null
        val found = anywhere.of(f) { SceneDetector.detectTurn(f, f.height) } ?: return null
        place = Area(0, (found.y.toInt() - ABOVE).coerceAtLeast(0), header.width, (found.y.toInt() + BELOW).coerceAtMost(header.height))
        return found
    }

    private companion object {
        const val SEARCH_MS = 250L
        // The colored badge is above it.
        const val ABOVE = 55
        const val BELOW = 35
    }
}
