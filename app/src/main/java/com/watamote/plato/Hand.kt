package com.watamote.plato

import android.content.ComponentName
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PointF
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import java.util.concurrent.Executors

/**
 * "Plato Geste", the small app that slides the finger for players who cannot do it. It is apart because
 * phones refuse to install by hand an app that asks for this permission: the advice does without.
 */
object Hand {
    enum class State { MISSING, NOT_ALLOWED, READY }

    /** What Android says of a gesture, or [SILENT] when Plato Geste does not run. */
    enum class Answer { DONE, CANCELLED, REFUSED, SILENT }

    /**
     * @param kind "slide" through all the points, "walk" from one to the next, or "tap" each of them
     * @param millis for all of it when it slides, otherwise for each point
     * @param hold how long to stay on the first point, and [stay] on the last one, when it walks
     */
    class Order(val kind: String, val points: List<PointF>, val millis: Long, val hold: Long = 0, val stay: Long = 0)

    private const val TAG = "PlatoHelper"
    private const val APP = "com.watamote.plato.hand"

    fun state(context: Context) = when {
        isReady(context) -> State.READY
        open(context) != null -> State.NOT_ALLOWED
        else -> State.MISSING
    }

    fun isReady(context: Context): Boolean {
        val allowed = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val service = ComponentName(APP, "$APP.TouchService")
        return allowed.split(':').any { ComponentName.unflattenFromString(it) == service }
    }

    /** Its screen, which explains what to allow. Null when it is not installed. */
    fun open(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(APP)

    /** One order after the other, away from the main thread: a phone that saves its battery can make it wait. */
    private val line = Executors.newSingleThreadExecutor()
    /** Kept open, so that the phone sees that we need the other app and does not pause it. */
    private var link: ContentProviderClient? = null

    /** @param then on another thread, once the finger has left the screen */
    fun send(context: Context, order: Order, then: (Answer) -> Unit) {
        val extras = Bundle().apply {
            putFloatArray("points", order.points.flatMap { listOf(it.x, it.y) }.toFloatArray())
            putLong("millis", order.millis)
            putLong("hold", order.hold)
            putLong("stay", order.stay)
        }
        // Once more when it was stopped since the last time.
        line.execute { then(ask(context, order.kind, extras) ?: ask(context, order.kind, extras) ?: Answer.SILENT) }
    }

    private fun connect(context: Context): ContentProviderClient? {
        if (context.packageManager.checkSignatures(context.packageName, APP) != PackageManager.SIGNATURE_MATCH) return null
        // Unstable: with the other kind, the phone would stop us together with it.
        return link ?: context.contentResolver.acquireUnstableContentProviderClient(APP).also { link = it }
    }

    private fun ask(context: Context, kind: String, extras: Bundle): Answer? = try {
        connect(context)?.call(kind, null, extras)?.getString("answer")?.let(Answer::valueOf)
    } catch (e: Exception) { // stopped or removed meanwhile
        Log.w(TAG, "no answer from the hand", e)
        link?.close()
        link = null
        null
    }
}
