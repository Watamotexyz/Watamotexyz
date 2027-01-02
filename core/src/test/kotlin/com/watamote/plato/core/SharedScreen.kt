package com.watamote.plato.core

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.Random
import kotlin.math.roundToInt

/** What is left of a screen that another phone shares in a call: smaller, then sent as a video, and as wide as this screen again. */
internal object SharedScreen {
    /**
     * @param down how much lower it is, in pixels of a screen that is 720 wide
     * @param size of the picture that is sent, compared with a screen that is 720 wide
     */
    fun of(f: Frame, down: Int = 40, size: Float = 0.73f): Frame {
        val whole = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
        val move = down * f.width / 720
        whole.setRGB(0, move, f.width, f.height - move, f.pixels, 0, f.width)
        val w = (360 * size).roundToInt() * 2
        val h = (w * f.height.toFloat() / f.width / 2).roundToInt() * 2
        val sent = scaled(whole, w, h)
        val seen = scaled(sent(sent.getRGB(0, 0, w, h, null, 0, w), w, h), f.width, f.height)
        return Frame(f.width, f.height, seen.getRGB(0, 0, f.width, f.height, null, 0, f.width))
    }

    /** The same for a picture that was drawn in the size of a [Frame], for which the screen has twice as many pixels. */
    fun ofFrame(f: Frame, down: Int = 40): Frame {
        val w = 2 * f.width
        val screen = of(Frame(w, 2 * f.height, IntArray(w * 2 * f.height) { f.pixels[it / w / 2 * f.width + it % w / 2] }), down)
        return Frame.downscale(screen.pixels, screen.width, screen.height)
    }

    private fun scaled(image: BufferedImage, w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().run {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(image, 0, 0, w, h, null)
            dispose()
        }
    }

    /** A video keeps one color for four pixels, and neither that nor the light is exact. */
    private fun sent(pixels: IntArray, w: Int, h: Int): BufferedImage {
        val random = Random(1)
        fun light(c: Int) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        fun round(x: Float, step: Int) = (x / step).roundToInt() * step.toFloat()
        val halfW = w / 2
        val halfH = h / 2
        val blue = FloatArray(halfW * halfH)
        val red = FloatArray(halfW * halfH)
        for (i in blue.indices) {
            val x = i % halfW * 2
            val y = i / halfW * 2
            val four = intArrayOf(pixels[y * w + x], pixels[y * w + x + 1], pixels[(y + 1) * w + x], pixels[(y + 1) * w + x + 1])
            blue[i] = round(four.map { (it.blue - light(it)) / 1.8556f }.average().toFloat(), 3)
            red[i] = round(four.map { (it.red - light(it)) / 1.5748f }.average().toFloat(), 3)
        }
        /** Between the middles of four of these. */
        fun between(colors: FloatArray, x: Int, y: Int): Float {
            val cx = ((x - 0.5f) / 2).coerceIn(0f, halfW - 1f)
            val cy = ((y - 0.5f) / 2).coerceIn(0f, halfH - 1f)
            val x0 = cx.toInt()
            val y0 = cy.toInt()
            val x1 = minOf(x0 + 1, halfW - 1)
            val y1 = minOf(y0 + 1, halfH - 1)
            val fx = cx - x0
            val fy = cy - y0
            return (colors[y0 * halfW + x0] * (1 - fx) + colors[y0 * halfW + x1] * fx) * (1 - fy) + (colors[y1 * halfW + x0] * (1 - fx) + colors[y1 * halfW + x1] * fx) * fy
        }
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) {
            val b = between(blue, x, y)
            val r = between(red, x, y)
            val l = round(light(pixels[y * w + x]), 3) + random.nextInt(5) - 2
            fun part(v: Float) = v.roundToInt().coerceIn(0, 255)
            out.setRGB(x, y, argb(part(l + 1.5748f * r), part(l - 0.1873f * b - 0.4681f * r), part(l + 1.8556f * b)))
        }
        return out
    }
}
