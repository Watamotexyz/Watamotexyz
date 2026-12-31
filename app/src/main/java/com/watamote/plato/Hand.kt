package com.watamote.plato

import android.content.ComponentName
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.util.concurrent.Executors

/**
 * "Plato Auto", the small app that touches the screen in place of the player. It is apart because
 * phones refuse to install by hand an app that asks for this permission: the advice does without.
 */
object Hand {
    enum class State { MISSING, NOT_ALLOWED, READY }

    private const val TAG = "PlatoHelper"
    const val APP = "com.watamote.plato.hand"
    private const val TOUCH_MS = 80L
    private const val SLIDE_MS = 300L
    private const val ANSWER_MS = 1000L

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

    /** @param then on another thread, whether the order was taken */
    fun touch(context: Context, at: PointF, millis: Long = TOUCH_MS, then: (Boolean) -> Unit = {}) =
        draw(context, floatArrayOf(at.x, at.y), millis, then)

    fun slide(context: Context, from: PointF, to: PointF) =
        draw(context, floatArrayOf(from.x, from.y, to.x, to.y), SLIDE_MS)

    fun follow(context: Context, points: List<PointF>, millis: Long) =
        draw(context, points.flatMap { listOf(it.x, it.y) }.toFloatArray(), millis)

    /** One order after the other, away from the main thread: a phone that saves its battery can make it wait. */
    private val line = Executors.newSingleThreadExecutor()
    /** Kept open, so that the phone sees that we need the other app and does not pause it. */
    private var link: ContentProviderClient? = null
    @Volatile private var wasRefused = false
    /** Since when an order has no answer, or 0. */
    @Volatile private var waitsSince = 0L

    /** Allowed by the user, but the phone stopped or paused it to save its battery. */
    val isPaused: Boolean
        get() {
            val since = waitsSince
            return wasRefused || since != 0L && SystemClock.uptimeMillis() - since > ANSWER_MS
        }

    /** What keeps us from playing alone when the user wants it, or null. */
    fun trouble(context: Context, options: Options) = when {
        !options.playsAlone -> null
        !isReady(context) -> "Pour que je joue seul, ouvre Plato Helper"
        isPaused -> "Plato Auto est en pause : ouvre Plato Helper"
        else -> null
    }

    /** Wakes the other app up before it is needed. */
    fun prepare(context: Context) {
        if (isReady(context)) line.execute { connect(context) }
    }

    private fun connect(context: Context): ContentProviderClient? {
        if (context.packageManager.checkSignatures(context.packageName, APP) != PackageManager.SIGNATURE_MATCH) return null
        // Unstable: with the other kind, the phone would stop us together with it.
        return link ?: context.contentResolver.acquireUnstableContentProviderClient(APP).also { link = it }
    }

    /** The answer only says that the order was taken: what happened shows on the screen. */
    private fun draw(context: Context, points: FloatArray, millis: Long, then: (Boolean) -> Unit = {}) {
        val order = Bundle().apply {
            putFloatArray("points", points)
            putLong("millis", millis)
        }
        line.execute {
            waitsSince = SystemClock.uptimeMillis()
            // Once more when it was stopped since the last time.
            val done = ask(context, order) || ask(context, order)
            waitsSince = 0
            wasRefused = !done
            if (!done) Log.w(TAG, "the hand did not take the order")
            then(done)
        }
    }

    private fun ask(context: Context, order: Bundle): Boolean = try {
        connect(context)?.call("draw", null, order)?.getBoolean("done") == true
    } catch (e: Exception) { // stopped or removed meanwhile
        Log.w(TAG, "no answer from the hand", e)
        link?.close()
        link = null
        false
    }
}
