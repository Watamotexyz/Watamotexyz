package com.watamote.plato

import android.content.Context
import com.watamote.plato.core.WordLanguage

/** What the user chose, shared by the main screen and the menu shown above the game. */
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

    private fun language(key: String) = saved.getString(key, null)?.let { name -> WordLanguage.entries.find { it.name == name } }

    /** What the games of Bankroll showed so far, see [com.watamote.plato.core.BankrollFacts]. */
    var bankrollPrices: String
        get() = saved.getString("bankroll_prices", null).orEmpty()
        set(value) = saved.edit().putString("bankroll_prices", value).apply()

    /** Whether the last game of dominoes was "all fives": nothing on the screen tells. */
    var dominoFives: Boolean
        get() = saved.getBoolean("domino_fives", false)
        set(value) = saved.edit().putBoolean("domino_fives", value).apply()
}
