package com.watamote.plato

import android.content.Context
import com.watamote.plato.core.OchoRules
import com.watamote.plato.core.SpellLanguage
import com.watamote.plato.core.WordLanguage
import com.watamote.plato.core.WordLength

/** What the user chose, in the menu of the portal. */
class Options(context: Context) {
    private val saved = context.getSharedPreferences("options", Context.MODE_PRIVATE)

    /** Whether the user wants help with this game. */
    fun isOn(game: GameKind) = saved.getBoolean("help_${game.name}", true)

    fun setOn(game: GameKind, isOn: Boolean) = saved.edit().putBoolean("help_${game.name}", isOn).apply()

    /** What the user adds to every strength advised in mini golf, in percent of it. */
    var golfCorrection: Int
        get() = saved.getInt("golf_correction", 0)
        set(value) = saved.edit().putInt("golf_correction", value.coerceIn(-30, 30)).apply()

    /** The language of the word game, when the user chose it. */
    var wordLanguage: WordLanguage?
        get() = language("word_language")
        set(value) = saved.edit().putString("word_language", value?.name).apply()

    /** The one of the last game, for those that do not tell. */
    var lastWordLanguage: WordLanguage
        get() = language("last_word_language") ?: WordLanguage.FRENCH
        set(value) = saved.edit().putString("last_word_language", value.name).apply()

    /** The words to show first; null for those that bring the most points. */
    var wordLength: WordLength?
        get() = saved.getString("word_length", null)?.let { name -> WordLength.entries.find { it.name == name } }
        set(value) = saved.edit().putString("word_length", value?.name).apply()

    /** In the word game, a touch is enough instead of a slide of the finger, see [Tracer]. */
    var helpsFingers: Boolean
        get() = saved.getBoolean("helps_fingers", false)
        set(value) = saved.edit().putBoolean("helps_fingers", value).apply()

    /** The way of touching that worked the last time, or null. */
    var traceWay: Tracer.Way?
        get() = saved.getString("trace_way", null)?.let { name -> Tracer.Way.entries.find { it.name == name } }
        set(value) = saved.edit().putString("trace_way", value?.name).apply()

    private fun language(key: String) = saved.getString(key, null)?.let { name -> WordLanguage.entries.find { it.name == name } }

    /** The language of the last game of Spelldown. */
    var lastSpellLanguage: SpellLanguage
        get() = saved.getString("last_spell_language", null).let { name -> SpellLanguage.entries.find { it.name == name } } ?: SpellLanguage.FRENCH
        set(value) = saved.edit().putString("last_spell_language", value.name).apply()

    /** Words that Spelldown does not know. */
    fun refusedWords(language: SpellLanguage): Set<String> = saved.getStringSet("refused_${language.name}", null).orEmpty().toSet()

    fun refuseWord(language: SpellLanguage, word: String) =
        saved.edit().putStringSet("refused_${language.name}", refusedWords(language) + word).apply()

    /** What the games of Bankroll showed so far, see [com.watamote.plato.core.BankrollFacts]. */
    var bankrollPrices: String
        get() = saved.getString("bankroll_prices", null).orEmpty()
        set(value) = saved.edit().putString("bankroll_prices", value).apply()

    /** What earlier games of Ocho taught about the rules. */
    var ochoRules: OchoRules
        get() {
            fun known(key: String) = if (saved.contains(key)) saved.getBoolean(key, false) else null
            return OchoRules(known("ocho_reverse_skips"), known("ocho_plays_drawn"))
        }
        set(value) = saved.edit().apply {
            value.reverseSkips?.let { putBoolean("ocho_reverse_skips", it) }
            value.playsDrawn?.let { putBoolean("ocho_plays_drawn", it) }
        }.apply()

    /** Whether the last game of dominoes was "all fives": nothing on the screen tells. */
    var dominoFives: Boolean
        get() = saved.getBoolean("domino_fives", false)
        set(value) = saved.edit().putBoolean("domino_fives", value).apply()
}
