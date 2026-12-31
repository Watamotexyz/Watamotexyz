package com.watamote.plato

import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import com.watamote.plato.core.Area
import com.watamote.plato.core.Frame
import com.watamote.plato.core.Reduction
import com.watamote.plato.core.SceneDetector
import java.nio.ByteOrder

/** Mirrors the screen and hands out the latest image on demand. Use from [handler]'s thread. */
class ScreenCapture(
    projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    densityDpi: Int,
    handler: Handler
) {
    val reduction = Reduction(width, height)
    /** The part of the frame that tells whose turn it is. */
    val header = SceneDetector.header(reduction.width, reduction.height)
    /** Called whenever something changed on the screen, with the time it was shown in nanoseconds. */
    var onImage: ((shownAt: Long) -> Unit)? = null

    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private var latest: Image? = null
    private val pixels = IntArray(width * height)
    private val display = projection.createVirtualDisplay(
        "plato-capture", width, height, densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler
    )

    init {
        reader.setOnImageAvailableListener({ r ->
            r.acquireLatestImage()?.let {
                latest?.close()
                latest = it
                onImage?.invoke(if (it.timestamp > 0) it.timestamp else System.nanoTime())
            }
        }, handler)
    }

    /** @param area only this part of the frame, which is much faster */
    fun grab(area: Area = Area(0, 0, reduction.width, reduction.height)): Frame? =
        if (read(reduction.onScreen(area))) reduction.reduce(pixels, area) else null

    /** The same with every pixel of the screen, to read small text. */
    fun grabSharp(area: Area): Frame? {
        val part = reduction.onScreen(area)
        return if (read(part)) Frame(part.width, part.height, pixels.copyOf(part.width * part.height)) else null
    }

    /** Copies a part of the screen into [pixels]. */
    private fun read(part: Area): Boolean {
        val plane = latest?.planes?.get(0) ?: return false
        val ints = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        val stride = plane.rowStride / 4
        for (y in 0 until part.height) {
            ints.position((part.top + y) * stride + part.left)
            ints.get(pixels, y * part.width, part.width)
        }
        // RGBA bytes read little-endian give ABGR: swap red and blue.
        for (i in 0 until part.width * part.height) {
            val c = pixels[i]
            pixels[i] = (c and 0xff00ff00.toInt()) or ((c and 0xff) shl 16) or ((c ushr 16) and 0xff)
        }
        return true
    }

    fun close() {
        onImage = null
        display?.release()
        latest?.close()
        latest = null
        reader.close()
    }
}
