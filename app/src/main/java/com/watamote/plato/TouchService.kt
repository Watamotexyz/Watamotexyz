package com.watamote.plato

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.PointF
import android.provider.Settings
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

    fun touch(at: PointF) = draw(Path().apply { moveTo(at.x, at.y) }, TOUCH_MS)

    fun slide(from: PointF, to: PointF) = draw(Path().apply { moveTo(from.x, from.y); lineTo(to.x, to.y) }, SLIDE_MS)

    private fun draw(path: Path, millis: Long) {
        val finger = GestureDescription.StrokeDescription(path, 0, millis)
        dispatchGesture(GestureDescription.Builder().addStroke(finger).build(), null, null)
    }

    companion object {
        private const val TOUCH_MS = 80L
        private const val SLIDE_MS = 300L

        /** Null until the user allows it in the settings of the phone. */
        @Volatile
        var instance: TouchService? = null
            private set

        fun isAllowed(context: Context): Boolean {
            val allowed = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val me = ComponentName(context, TouchService::class.java)
            return allowed.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
