package com.watamote.plato.analysis

import android.graphics.PointF

/**
 * User-driven calibration: the player taps the ball (we sample its exact color
 * on this skin) and the target hole. Skin- and map-proof because the user points
 * at the real objects instead of us guessing from colors.
 */
object CalibrationStore {
    enum class Mode { IDLE, AWAIT_BALL, AWAIT_HOLE }

    @Volatile var mode: Mode = Mode.IDLE
    @Volatile var ball: PointF? = null
    @Volatile var hole: PointF? = null
    @Volatile var ballColor: Int = 0
    @Volatile var hasBallColor: Boolean = false
    /** When true the capture pipeline keeps the ball position fresh by color. */
    @Volatile var trackBall: Boolean = true

    fun reset() {
        mode = Mode.IDLE
        ball = null; hole = null
        ballColor = 0; hasBallColor = false
    }

    val isCalibrating: Boolean get() = mode != Mode.IDLE

    val promptText: String
        get() = when (mode) {
            Mode.AWAIT_BALL -> "Touche ta BALLE"
            Mode.AWAIT_HOLE -> "Touche le TROU visé"
            Mode.IDLE -> ""
        }
}
