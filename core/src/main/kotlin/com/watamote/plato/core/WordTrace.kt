package com.watamote.plato.core

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Follows the finger of the player from one image to the next, by the tiles that are lit. They stay
 * so until the finger leaves, or a little longer: only the order of those that come together is not known.
 */
class WordTrace(private val columns: Int) {
    enum class End {
        /** All of the word, even if the finger is still there. */
        PLAYED,
        /** Most of it: the last tiles may have been too quick to be seen. */
        ALMOST,
        /** Something else: see [tiles]. */
        OTHER
    }

    /** Those of this stroke, in order. */
    var tiles: List<Int> = emptyList()
        private set
    /** Those of the previous one, as long as they are still lit. */
    private val old = HashSet<Int>()
    /** For how many images only some of them have been lit. */
    private var alone = 0
    /** What was lit the last time. */
    private var before: Set<Int> = emptySet()
    private var seenAt = 0L

    /**
     * @param lit now
     * @param path of the word that the player is asked for
     * @param time of this image, in milliseconds
     * @return what the finger has just done, or null while there is nothing to say
     */
    fun see(lit: Collection<Int>, path: List<Int>?, time: Long): End? {
        // They go dark together: those that do not are under the finger once more.
        if (old.retainAll(lit.toSet())) alone = 1 else if (alone > 0 && ++alone > STILL) old.clear()
        if (old.isEmpty()) alone = 0
        // The game may show once more what was played, all at once: no finger is that quick.
        val fresh = lit - before
        val isAgain = last.containsAll(fresh) && lit.containsAll(last) && (fresh.size > 2 || fresh.size == 2 && path?.containsAll(fresh) != true)
        if (isAgain || fresh.size > 2 + (time - seenAt) / TILE_MS) old.addAll(fresh)
        seenAt = time
        before = lit.toSet()
        val touched = lit - old
        if (touched.isEmpty()) {
            if (tiles.isEmpty()) return null
            val end = end(path)
            last = tiles
            tiles = emptyList()
            return end
        }
        val now = ArrayList(tiles)
        // Going back takes the last tile away.
        now.retainAll(touched.toSet())
        val added = (touched - now.toSet()).toMutableList()
        while (added.isNotEmpty()) {
            val from = now.lastOrNull()
            val next = when {
                // As the word goes, if that is possible.
                path != null && now.size < path.size && path[now.size] in added && path.subList(0, now.size) == now -> path[now.size]
                from == null -> added[0]
                else -> added.minByOrNull { distance(it, from) }!!
            }
            now.add(next)
            added.remove(next)
        }
        tiles = now
        if (path == null || !isAll(path, now)) return null
        // No need to wait until the finger leaves.
        last = now
        old.addAll(lit)
        tiles = emptyList()
        return End.PLAYED
    }

    /** The tiles of the stroke that has just ended. */
    var last: List<Int> = emptyList()
        private set

    /** Whether the finger went through the whole word, and nothing else. */
    private fun isAll(path: List<Int>, now: List<Int>) = path.containsAll(now) &&
        // A tile that was lit by the word before can still be: nobody sees that it is touched again.
        path.all { it in now || it in old } && 2 * now.size >= path.size

    private fun end(path: List<Int>?) =
        if (path != null && path.containsAll(tiles) && path[0] in tiles && tiles.size >= path.size - QUICK) End.ALMOST else End.OTHER

    private fun distance(a: Int, b: Int) = hypot(abs(a % columns - b % columns).toFloat(), abs(a / columns - b / columns).toFloat())

    private companion object {
        /** How many tiles the finger can go through between two images. */
        const val QUICK = 2
        const val STILL = 3
        /** That a quick finger takes for a tile. */
        const val TILE_MS = 50
    }
}

/** What was played during this round, whatever happens to the rest. */
class WordMemory {
    private var tiles: List<String> = emptyList()
    private val played = HashSet<String>()

    val words: Set<String> get() = played

    /** @return whether this is another round, and not only a letter that was read in another way */
    fun isNew(board: WordBoard): Boolean {
        val same = tiles.indices.count { it < board.tiles.size && tiles[it] == board.tiles[it] }
        return tiles.size != board.tiles.size || 2 * same < tiles.size
    }

    fun start(board: WordBoard) {
        if (isNew(board)) played.clear()
        tiles = board.tiles
    }

    fun add(word: String) {
        played.add(word)
    }
}
