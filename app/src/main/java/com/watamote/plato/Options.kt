package com.watamote.plato

import android.content.Context

/** What the user chose, shared by the main screen and the menu shown above the game. */
class Options(context: Context) {
    private val saved = context.getSharedPreferences("options", Context.MODE_PRIVATE)

    /** Play without waiting for the user, in the games where that is possible. */
    var playsAlone: Boolean
        get() = saved.getBoolean("plays_alone", false)
        set(value) = saved.edit().putBoolean("plays_alone", value).apply()

    /** What the user adds to every strength advised in mini golf, in percent of it. */
    var golfCorrection: Int
        get() = saved.getInt("golf_correction", 0)
        set(value) = saved.edit().putInt("golf_correction", value.coerceIn(-30, 30)).apply()

    /** What the games of Bankroll showed so far, see [com.watamote.plato.core.BankrollFacts]. */
    var bankrollPrices: String
        get() = saved.getString("bankroll_prices", null).orEmpty()
        set(value) = saved.edit().putString("bankroll_prices", value).apply()
}
