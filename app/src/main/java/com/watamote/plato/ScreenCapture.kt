package com.watamote.plato

import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import com.watamote.plato.core.Area
import com.watamote.plato.core.Memo
import com.watamote.plato.core.SceneDetector
import com.watamote.plato.core.Screen
import com.watamote.plato.core.Turn
import java.nio.ByteOrder

/** Mirrors the screen and hands out the latest image on demand. Use from [handler]'s thread. */
class ScreenCapture(
    projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    densityDpi: Int,
    handler: Handler
) {
    private val screen = Screen(width, height)
    val reduction get() = screen.reduction
    /** The part of the frame that tells whose turn it is. */
    private val header = SceneDetector.header(reduction.width, reduction.height)
    /** Called whenever something changed on the screen, with the time it was shown in nanoseconds. */
    var onImage: ((shownAt: Long) -> Unit)? = null

    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private var latest: Image? = null
    private val turns = Memo<Turn?>()
    private val display = projection.createVirtualDisplay(
        "plato-capture", width, height, densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler
    )

    init {
        reader.setOnImageAvailableListener({ r ->
            r.acquireLatestImage()?.let {
                latest?.close()
                latest = it
                val plane = it.planes[0]
                screen.show(plane.buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer(), plane.rowStride / 4)
                onImage?.invoke(if (it.timestamp > 0) it.timestamp else System.nanoTime())
            }
        }, handler)
    }

    /** "À votre tour" in the header, that most games have. */
    val turn get() = grab(header)?.let { top -> turns.of(top) { SceneDetector.detectTurn(top, top.height) } }

    /** @param area only this part of the frame, which is much faster */
    fun grab(area: Area = Area(0, 0, reduction.width, reduction.height)) = screen.grab(area)

    /** The same with every pixel of the screen, to read small text. */
    fun grabSharp(area: Area) = screen.grabSharp(area)

    fun close() {
        onImage = null
        display?.release()
        screen.show(null, 0)
        latest?.close()
        latest = null
        reader.close()
    }
}
