package com.watamote.plato

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View

/**
 * An invisible part of the screen that takes the touches, for fingers that cannot slide or aim well: where they
 * land is what counts. They can tremble, move or stay there.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class TouchPad(context: Context, private val onTap: (x: Float, y: Float) -> Unit) : View(context) {
    private var x = 0f
    private var y = 0f
    private var lastAt = 0L

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = event.rawX
                y = event.rawY
            }
            // All the fingers are gone: with one of them there, the phone would drop our gesture.
            MotionEvent.ACTION_UP -> if (event.eventTime - lastAt > AGAIN_MS) {
                lastAt = event.eventTime
                onTap(x, y)
            }
        }
        return true
    }

    private companion object {
        /** Two touches closer than that are one finger that trembles. */
        const val AGAIN_MS = 180L
    }
}
