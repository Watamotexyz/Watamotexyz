package com.watamote.plato.core

import java.nio.ByteBuffer
import kotlin.math.pow

enum class SpellLanguage(internal val file: String) {
    ENGLISH("spell_en.bin"), FRENCH("spell_fr.bin"), SPANISH("spell_es.bin")
}

/** The five-letter words of a language: see tools/spell_lists.py. They are known by their number, in alphabetical order. */
class SpellWords private constructor(data: IntArray) {
    val size = data.size

    /** Five bits for each letter: the first one is in the lowest. */
    internal val letters = IntArray(size) {
        var code = data[it] ushr 8
        var packed = 0
        repeat(LENGTH) {
            packed = packed shl 5 or code % ALPHABET.length
            code /= ALPHABET.length
        }
        packed
    }

    /** For each word, in which places it has each letter: a bit for each place. */
    private val places = ByteArray(size * ALPHABET.length).also { all ->
        for (word in 0 until size) for (i in 0 until LENGTH) {
            val at = word * ALPHABET.length + (letters[word] ushr 5 * i and 31)
            all[at] = (all[at].toInt() or (1 shl i)).toByte()
        }
    }

    private val hasTwice = BooleanArray(size) { word -> text(word).toSet().size < LENGTH }

    /** The same as [SpellRules.colors], faster. */
    internal fun colors(guess: Int, secret: Int): Int {
        if (hasTwice[guess]) return SpellRules.colors(letters[guess], letters[secret])
        val word = letters[guess]
        val from = secret * ALPHABET.length
        val a = places[from + (word and 31)].toInt()
        val b = places[from + (word ushr 5 and 31)].toInt()
        val c = places[from + (word ushr 10 and 31)].toInt()
        val d = places[from + (word ushr 15 and 31)].toInt()
        val e = places[from + (word ushr 20)].toInt()
        val greens = a and 1 or (b and 2) or (c and 4) or (d and 8) or (e and 16)
        // Minus a place is negative: its sign tells that the letter is in the word.
        val there = (-a ushr 31) or (-b ushr 31 shl 1) or (-c ushr 31 shl 2) or (-d ushr 31 shl 3) or (-e ushr 31 shl 4)
        return greens or (there xor greens shl 5)
    }

    /** Compared with the others, how likely each one is to be a secret word. */
    internal val weights = FloatArray(size) { i -> (data[i] and 255).let { if (it == 0) RARE else 10f.pow((it - 255) / 85f) } }

    /** Whether the game must know it. */
    fun isSure(word: Int) = weights[word] > RARE

    fun text(word: Int) = String(CharArray(LENGTH) { ALPHABET[letters[word] ushr 5 * it and 31] })

    private val numbers = HashMap<String, Int>(2 * size).also { for (i in 0 until size) it[text(i)] = i }

    /** The number of a word, or -1. */
    fun find(text: String) = numbers[text] ?: -1

    companion object {
        const val LENGTH = 5
        const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZÑ"
        private const val RARE = 0.0004f

        private val loaded = HashMap<SpellLanguage, SpellWords>()

        @Synchronized
        fun of(language: SpellLanguage) = loaded.getOrPut(language) {
            val bytes = SpellWords::class.java.getResourceAsStream("/${language.file}")!!.use { it.readBytes() }
            SpellWords(IntArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).asIntBuffer().get(it) })
        }

        /** The same five bits for each letter, for any word; null when it holds something else. */
        internal fun pack(text: String): Int? {
            var packed = 0
            for (i in text.indices.reversed()) {
                val letter = ALPHABET.indexOf(text[i])
                if (letter < 0) return null
                packed = packed shl 5 or letter
            }
            return packed
        }
    }
}
