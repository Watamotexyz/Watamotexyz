package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView

/** The few choices offered next to the round button. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class MenuView(context: Context, items: List<Item>, private val onClose: () -> Unit) : LinearLayout(context) {

    class Item(val label: String, val isOn: Boolean = false, val action: () -> Unit)

    init {
        orientation = VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.argb(240, 30, 34, 40))
            cornerRadius = dp(14f)
        }
        setPadding(0, dp(6f).toInt(), 0, dp(6f).toInt())
        for (item in items) {
            addView(TextView(context).apply {
                text = item.label
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(50f).toInt()
                setPadding(dp(18f).toInt(), 0, dp(18f).toInt(), 0)
                setTextColor(if (item.isOn) Color.rgb(90, 255, 120) else Color.WHITE)
                setOnClickListener {
                    onClose()
                    item.action()
                }
            })
        }
    }

    /** The window is told about touches around it, see [Overlay]. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onClose()
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    private fun dp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
}
