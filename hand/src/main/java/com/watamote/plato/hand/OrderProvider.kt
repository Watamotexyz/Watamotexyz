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

/** Where Plato Helper asks for a touch. Nobody else may: the caller must be signed like us. */
class OrderProvider : ContentProvider() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() = true

    /** See Hand in Plato Helper for the other side. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val packages = requireNotNull(context).packageManager
        if (packages.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Only for Plato Helper")
        }
        val points = extras?.getFloatArray("points")
        val millis = extras?.getLong("millis") ?: 0L
        val hand = TouchService.instance
        val done = method == "draw" && hand != null && millis > 0 &&
            points != null && points.size >= 2 && points.size % 2 == 0 && points.all { it >= 0f }
        if (done) main.post { hand!!.draw(points!!, millis) }
        return Bundle().apply { putBoolean("done", done) }
    }

    // There is no data here.
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}
