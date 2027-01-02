package com.watamote.plato

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import com.google.android.material.button.MaterialButtonToggleGroup
import com.watamote.plato.core.WordLanguage
import com.watamote.plato.core.WordLength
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

        choose(views.words, mapOf(views.wordsAuto.id to null, views.wordsFrench.id to WordLanguage.FRENCH, views.wordsEnglish.id to WordLanguage.ENGLISH),
            options.wordLanguage) { options.wordLanguage = it }
        choose(views.lengths, mapOf(views.lengthAny.id to null, views.lengthShort.id to WordLength.SHORT, views.lengthMedium.id to WordLength.MEDIUM,
            views.lengthLong.id to WordLength.LONG), options.wordLength) { options.wordLength = it }

        views.fingers.isChecked = options.helpsFingers
        showHand()
        views.fingers.setOnCheckedChangeListener { _, isOn ->
            options.helpsFingers = isOn
            showHand()
            onAction(Action.RECOMPUTE)
        }
        views.hand.setOnClickListener {
            Hand.open(context)?.let { hand ->
                onClose()
                context.startActivity(hand.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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

    /** What is missing to slide the finger for the user. */
    private fun showHand() = with(views.hand) {
        visibility = if (options.helpsFingers) View.VISIBLE else View.GONE
        val state = Hand.state(context)
        setText(when (state) {
            Hand.State.MISSING -> R.string.hand_missing
            Hand.State.NOT_ALLOWED -> R.string.hand_not_allowed
            Hand.State.READY -> R.string.hand_ready
        })
        setTextColor(context.getColor(if (state == Hand.State.READY) R.color.portal else R.color.warning))
    }

    /** One of several buttons, each with what it stands for. */
    private fun <T> choose(group: MaterialButtonToggleGroup, values: Map<Int, T>, now: T, set: (T) -> Unit) {
        group.check(values.entries.first { it.value == now }.key)
        group.addOnButtonCheckedListener { _, id, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            set(values.getValue(id))
            onAction(Action.SETTINGS)
        }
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
