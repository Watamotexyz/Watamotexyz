package com.watamote.plato

import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import com.watamote.plato.core.Frame
import java.nio.ByteOrder

/** Mirrors the screen and hands out the latest image on demand. Use from [handler]'s thread. */
class ScreenCapture(
    projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    densityDpi: Int,
    handler: Handler
) {
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private var latest: Image? = null
    private val full = IntArray(width * height)
    private val display = projection.createVirtualDisplay(
        "plato-capture", width, height, densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler
    )

    init {
        reader.setOnImageAvailableListener({ r ->
            r.acquireLatestImage()?.let {
                latest?.close()
                latest = it
            }
        }, handler)
    }

    fun grab(): Frame? {
        val plane = latest?.planes?.get(0) ?: return null
        val ints = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        val stride = plane.rowStride / 4
        for (y in 0 until height) {
            ints.position(y * stride)
            ints.get(full, y * width, width)
        }
        // RGBA bytes read little-endian give ABGR: swap red and blue.
        for (i in full.indices) {
            val c = full[i]
            full[i] = (c and 0xff00ff00.toInt()) or ((c and 0xff) shl 16) or ((c ushr 16) and 0xff)
        }
        return Frame.downscale(full, width, height)
    }

    fun close() {
        display?.release()
        latest?.close()
        latest = null
        reader.close()
    }
}
