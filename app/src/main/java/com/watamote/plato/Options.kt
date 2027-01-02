package com.watamote.plato

import android.content.Context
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

    private fun language(key: String) = saved.getString(key, null)?.let { name -> WordLanguage.entries.find { it.name == name } }

    /** What the games of Bankroll showed so far, see [com.watamote.plato.core.BankrollFacts]. */
    var bankrollPrices: String
        get() = saved.getString("bankroll_prices", null).orEmpty()
        set(value) = saved.edit().putString("bankroll_prices", value).apply()
}
