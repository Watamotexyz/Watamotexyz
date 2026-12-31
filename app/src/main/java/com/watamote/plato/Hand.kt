package com.watamote.plato

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * "Plato Auto", the small app that touches the screen in place of the player. It is apart because
 * phones refuse to install by hand an app that asks for this permission: the advice does without.
 */
object Hand {
    enum class State { MISSING, NOT_ALLOWED, READY }

    private const val TAG = "PlatoHelper"
    private const val APP = "com.watamote.plato.hand"
    private const val TOUCH_MS = 80L
    private const val SLIDE_MS = 300L

    fun state(context: Context) = when {
        isReady(context) -> State.READY
        open(context) != null -> State.NOT_ALLOWED
        else -> State.MISSING
    }

    /** Installed, and allowed by the user in the settings of the phone. */
    fun isReady(context: Context): Boolean {
        val allowed = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val service = ComponentName(APP, "$APP.TouchService")
        return allowed.split(':').any { ComponentName.unflattenFromString(it) == service }
    }

    /** Its screen, which explains what to allow. Null when it is not installed. */
    fun open(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(APP)

    fun touch(context: Context, at: PointF) = draw(context, floatArrayOf(at.x, at.y), TOUCH_MS)

    fun slide(context: Context, from: PointF, to: PointF) =
        draw(context, floatArrayOf(from.x, from.y, to.x, to.y), SLIDE_MS)

    fun follow(context: Context, points: List<PointF>, millis: Long) =
        draw(context, points.flatMap { listOf(it.x, it.y) }.toFloatArray(), millis)

    /** The answer only says that the order was taken: what happened shows on the screen. */
    private fun draw(context: Context, points: FloatArray, millis: Long) {
        if (context.packageManager.checkSignatures(context.packageName, APP) != PackageManager.SIGNATURE_MATCH) return
        val order = Bundle().apply {
            putFloatArray("points", points)
            putLong("millis", millis)
        }
        val answer = try {
            context.contentResolver.call(Uri.parse("content://$APP"), "draw", null, order)
        } catch (e: RuntimeException) { // stopped or removed meanwhile
            Log.e(TAG, "no answer from the hand", e)
            null
        }
        if (answer?.getBoolean("done") != true) Log.w(TAG, "the hand did not take the order")
    }
}
