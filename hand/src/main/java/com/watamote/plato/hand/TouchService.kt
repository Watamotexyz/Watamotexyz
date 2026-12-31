package com.watamote.plato.hand

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/** Touches the screen in place of the player, which Android only lets an accessibility service do. */
class TouchService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    /** @param points x, y of each point the finger goes through; a single one is a simple touch */
    fun draw(points: FloatArray, millis: Long) {
        val path = Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size - 1 step 2) lineTo(points[i], points[i + 1])
        }
        val finger = GestureDescription.StrokeDescription(path, 0, millis)
        dispatchGesture(GestureDescription.Builder().addStroke(finger).build(), null, null)
    }

    companion object {
        /** Null until the user allows it in the settings of the phone. */
        @Volatile
        var instance: TouchService? = null
            private set
    }
}
