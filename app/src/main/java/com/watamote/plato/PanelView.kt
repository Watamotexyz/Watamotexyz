package com.watamote.plato

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import com.watamote.plato.core.WordLanguage
import com.watamote.plato.databinding.PanelBinding

/** The menu of the round button: what to help with, and the settings of the games. It covers the whole screen. */
@SuppressLint("ViewConstructor")
class PanelView(
    context: Context,
    state: State,
    private val onAction: (Action) -> Unit,
    private val onClose: () -> Unit
) : FrameLayout(ContextThemeWrapper(context, R.style.Theme_PlatoHelper)) {

    /** @param playing the game that has an advice on screen */
    class State(val playing: GameKind?, val canSkip: Boolean, val showsDetection: Boolean)

    enum class Action {
        /** Look at the game again. */
        RECOMPUTE,
        /** Another advice for the same thing. */
        SKIP,
        SWITCH_DETECTION,
        /** One of the [Options] of a game changed. */
        SETTINGS,
        STOP
    }

    private val options = Options(context)
    private val views = PanelBinding.inflate(LayoutInflater.from(this.context), this)
    private val spin = ObjectAnimator.ofFloat(views.portal, View.ROTATION, 0f, 360f).apply {
        duration = 9000
        interpolator = LinearInterpolator()
        repeatCount = ObjectAnimator.INFINITE
    }

    init {
        setBackgroundColor(context.getColor(R.color.scrim))
        // Around the panel: closes it, and the game does not get that touch.
        setOnClickListener { onClose() }
        views.close.setOnClickListener { onClose() }
        views.state.text = state.playing?.let { context.getString(R.string.panel_playing, it.title) } ?: context.getString(R.string.panel_waiting)

        showGolf()
        views.golfLess.setOnClickListener { changeGolf(-GOLF_STEP) }
        views.golfMore.setOnClickListener { changeGolf(GOLF_STEP) }

        val languages = mapOf(views.wordsAuto.id to null, views.wordsFrench.id to WordLanguage.FRENCH, views.wordsEnglish.id to WordLanguage.ENGLISH)
        views.words.check(languages.entries.first { it.value == options.wordLanguage }.key)
        views.words.addOnButtonCheckedListener { _, id, isChecked ->
            if (isChecked) {
                options.wordLanguage = languages[id]
                onAction(Action.SETTINGS)
            }
        }

        views.detection.isChecked = state.showsDetection
        views.detection.setOnCheckedChangeListener { _, _ -> onAction(Action.SWITCH_DETECTION) }

        views.skip.visibility = if (state.canSkip) View.VISIBLE else View.GONE
        if (state.playing == GameKind.POOL) views.skip.setText(R.string.choose_balls)
        views.skip.setOnClickListener { finish(Action.SKIP) }
        views.recompute.setOnClickListener { finish(Action.RECOMPUTE) }
        views.stop.setOnClickListener { finish(Action.STOP) }
    }

    private fun finish(action: Action) {
        onClose()
        onAction(action)
    }

    private fun changeGolf(change: Int) {
        options.golfCorrection += change
        showGolf()
        onAction(Action.SETTINGS)
    }

    private fun showGolf() {
        val now = options.golfCorrection
        views.golf.text = if (now == 0) "0 %" else "%+d %%".format(now)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        spin.start()
        views.card.apply {
            scaleX = 0.9f
            scaleY = 0.9f
            alpha = 0f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
        }
    }

    override fun onDetachedFromWindow() {
        spin.cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val GOLF_STEP = 4
    }
}
