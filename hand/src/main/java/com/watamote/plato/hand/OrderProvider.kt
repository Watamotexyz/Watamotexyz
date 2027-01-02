package com.watamote.plato.hand

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.watamote.plato.hand.TouchService.Spot
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Where Plato Helper asks for a gesture. Nobody else may: the caller must be signed like us. */
class OrderProvider : ContentProvider() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() = true

    /** See Hand in Plato Helper for the other side. It gets its answer once the finger has left the screen. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val packages = requireNotNull(context).packageManager
        if (packages.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Only for Plato Helper")
        }
        val numbers = extras?.getFloatArray("points")
        val millis = extras?.getLong("millis") ?: 0L
        val hold = extras?.getLong("hold") ?: 0L
        val stay = extras?.getLong("stay") ?: 0L
        val hand = TouchService.instance
        if (hand == null || millis <= 0 || numbers == null || numbers.size < 2 || numbers.size % 2 != 0 || numbers.any { it < 0f }) return answer(null)
        val points = numbers.toList().chunked(2) { (x, y) -> Spot(x, y) }
        val answers = ArrayBlockingQueue<TouchService.Answer>(1)
        main.post {
            when (method) {
                "slide" -> hand.slide(points, millis, answers::offer)
                "walk" -> hand.walk(points, maxOf(hold, 1), millis, maxOf(stay, 1), answers::offer)
                "tap" -> hand.tap(points, millis, answers::offer)
                else -> answers.offer(TouchService.Answer.REFUSED)
            }
        }
        return answer(answers.poll(hold + stay + millis * points.size + LATE_MS, TimeUnit.MILLISECONDS))
    }

    /** @param what null when nothing could be done, or when Android never answered */
    private fun answer(what: TouchService.Answer?) = Bundle().apply { putString("answer", what?.name) }

    // There is no data here.
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

    private companion object {
        const val LATE_MS = 3000L
    }
}
