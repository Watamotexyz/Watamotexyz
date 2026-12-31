package com.watamote.plato

import android.content.Context

/** What the user chose, shared by the main screen and the menu shown above the game. */
class Options(context: Context) {
    private val saved = context.getSharedPreferences("options", Context.MODE_PRIVATE)

    /** Play "4 in a row" and "dots and boxes" without waiting for the user. */
    var playsAlone: Boolean
        get() = saved.getBoolean("plays_alone", false)
        set(value) = saved.edit().putBoolean("plays_alone", value).apply()
}
