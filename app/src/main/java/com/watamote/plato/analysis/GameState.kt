package com.watamote.plato.analysis

import android.graphics.PointF

/**
 * Shared state produced by the capture-and-analyze pipeline and consumed
 * by the floating overlay to draw trajectories.
 */
data class GameState(
    val detected: Boolean,
    val ball: PointF? = null,
    val hole: PointF? = null,
    val obstacles: List<FloatArray> = emptyList(),
    val trajectory: List<PointF> = emptyList(),
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val fps: Float = 0f,
    val label: String = "",
    val calibrating: Boolean = false,
    val prompt: String = ""
) {
    companion object {
        val EMPTY = GameState(false)
    }
}

object GameStateBus {
    @Volatile private var _state: GameState = GameState.EMPTY
    private val listeners = mutableListOf<(GameState) -> Unit>()

    val state: GameState get() = _state

    fun publish(s: GameState) {
        _state = s
        synchronized(listeners) {
            listeners.toList()
        }.forEach { it(s) }
    }

    fun subscribe(l: (GameState) -> Unit): () -> Unit {
        synchronized(listeners) { listeners += l }
        l(_state)
        return { synchronized(listeners) { listeners -= l } }
    }
}
