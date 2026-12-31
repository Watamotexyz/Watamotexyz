package com.watamote.plato.core

import java.nio.ByteBuffer

enum class WordLanguage(internal val file: String, internal val label: String) {
    ENGLISH("words_en.bin", "MINIMUMLETTERS"),
    FRENCH("words_fr.bin", "LETTRESMINIMALES")
}

/** All the words of a language, as a graph of letters: see tools/word_lists.py. */
class WordDictionary private constructor(private val edges: IntArray) {
    /** Where the first letters are. */
    internal val start get() = edges[0]

    /** The edge for a letter among those that start at [from], or 0. */
    internal fun follow(from: Int, letter: Char): Int {
        if (from == 0) return 0
        var i = from
        while (true) {
            val edge = edges[i++]
            if (edge ushr 3 and 31 == letter - 'A') return edge
            if (edge and 4 != 0) return 0
        }
    }

    /** 0 when it is not a word, 1 when every list has it, 2 when only some do. */
    fun find(word: String): Int {
        var edge = 0
        var from = start
        for (letter in word) {
            edge = follow(from, letter)
            if (edge == 0) return 0
            from = next(edge)
        }
        return end(edge)
    }

    companion object {
        internal fun next(edge: Int) = edge ushr 8
        internal fun end(edge: Int) = edge and 3

        private val loaded = HashMap<WordLanguage, WordDictionary>()

        @Synchronized
        fun of(language: WordLanguage) = loaded.getOrPut(language) {
            val bytes = WordDictionary::class.java.getResourceAsStream("/${language.file}")!!.use { it.readBytes() }
            WordDictionary(IntArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).asIntBuffer().get(it) })
        }
    }
}
