package com.watamote.plato

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.widget.LinearLayout
import com.google.android.material.materialswitch.MaterialSwitch

/** One switch for each game, in the panel of the portal. */
class GameSwitches(context: Context, attributes: AttributeSet?) : LinearLayout(context, attributes) {
    private val options = Options(context)

    init {
        orientation = VERTICAL
        for (kind in GameKind.entries - SOON) addView(MaterialSwitch(context).apply {
            text = kind.title
            textSize = 16f
            minHeight = dp(42f)
            compoundDrawablePadding = dp(14f)
            setCompoundDrawablesRelativeWithIntrinsicBounds(kind.icon, 0, 0, 0)
            isChecked = options.isOn(kind)
            setOnCheckedChangeListener { _, isOn -> options.setOn(kind, isOn) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun dp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

    private companion object {
        /** Their help is not ready yet. */
        val SOON = setOf(GameKind.OCHO, GameKind.DOMINO)
    }
}
