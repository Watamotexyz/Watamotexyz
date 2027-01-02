package com.watamote.plato.hand

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/** Touches the screen in place of the player, which Android only lets an accessibility service do. */
class TouchService : AccessibilityService() {
    /** What Android says of a gesture. That it was done does not tell whether the game took it. */
    enum class Answer { DONE, CANCELLED, REFUSED }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    /** Through all the points without lifting the finger, always at the same speed. */
    fun slide(points: List<Spot>, millis: Long, then: (Answer) -> Unit) = send(StrokeDescription(path(points), 0, millis), then)

    /**
     * The same, one point after the other: Android only says every 100 ms where the finger is, but always
     * at the end of a stroke. It stays on the first point for [hold] and on the last one for [stay].
     */
    fun walk(points: List<Spot>, hold: Long, millis: Long, stay: Long, then: (Answer) -> Unit) {
        fun leg(before: StrokeDescription, to: Int) {
            val isLast = to == points.size
            val path = if (isLast) path(points.takeLast(1)) else path(points.subList(to - 1, to + 1))
            val now = before.continueStroke(path, 0, if (isLast) stay else millis, !isLast)
            send(now) { if (it == Answer.DONE && !isLast) leg(now, to + 1) else then(it) }
        }
        val press = StrokeDescription(path(points.take(1)), 0, hold, true)
        send(press) { if (it == Answer.DONE) leg(press, 1) else then(it) }
    }

    /** Touches them one after the other. */
    fun tap(points: List<Spot>, millis: Long, then: (Answer) -> Unit) {
        send(StrokeDescription(path(points.take(1)), 0, millis)) {
            if (it == Answer.DONE && points.size > 1) tap(points.drop(1), millis, then) else then(it)
        }
    }

    private fun path(points: List<Spot>) = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (p in points.drop(1)) lineTo(p.x, p.y)
    }

    private fun send(stroke: StrokeDescription, then: (Answer) -> Unit) {
        val listener = object : GestureResultCallback() {
            override fun onCompleted(gesture: GestureDescription?) = then(Answer.DONE)
            override fun onCancelled(gesture: GestureDescription?) = then(Answer.CANCELLED)
        }
        if (!dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), listener, null)) then(Answer.REFUSED)
    }

    class Spot(val x: Float, val y: Float)

    companion object {
        /** Null until the user allows it in the settings of the phone. */
        @Volatile
        var instance: TouchService? = null
            private set
    }
}
