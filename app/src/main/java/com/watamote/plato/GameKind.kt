package com.watamote.plato

import androidx.annotation.DrawableRes

/** The games that we help with, in the order of the menu. Each one can be turned off, see [Options.isOn]. */
enum class GameKind(val title: String, @DrawableRes val icon: Int) {
    FOUR("Puissance 4", R.drawable.game_four),
    BOXES("Petits carrés", R.drawable.game_boxes),
    GOLF("Mini golf", R.drawable.game_golf),
    WORDS("Boîte à mots", R.drawable.game_words),
    BANKROLL("Bankroll", R.drawable.game_bankroll),
    OCHO("Ocho", R.drawable.game_ocho),
    DOMINO("Dominos", R.drawable.game_domino),
    CHESS("Échecs", R.drawable.game_chess),
    DRAUGHTS("Dames", R.drawable.game_draughts),
    POOL("Billard", R.drawable.game_pool),
    SPELLDOWN("Spelldown", R.drawable.game_spell),
    BUBBLES("Bubble Bay", R.drawable.game_bubbles),
    BOWLING("Bowling", R.drawable.game_bowling)
}
