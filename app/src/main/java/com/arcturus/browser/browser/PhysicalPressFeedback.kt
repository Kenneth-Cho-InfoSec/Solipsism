package com.arcturus.browser.browser

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.animation.TimeInterpolator
import android.view.View

/**
 * Adds the browser chrome's press animation using a [StateListAnimator] so click and
 * accessibility dispatch remain completely handled by [View].
 */
internal fun View.applyPhysicalPressFeedback(
    pressInterpolator: TimeInterpolator,
    releaseInterpolator: TimeInterpolator
) {
    fun scaleAnimator(scale: Float, durationMs: Long, animInterpolator: TimeInterpolator) =
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(this@applyPhysicalPressFeedback, View.SCALE_X, scale),
                ObjectAnimator.ofFloat(this@applyPhysicalPressFeedback, View.SCALE_Y, scale),
            )
            duration = durationMs
            interpolator = animInterpolator
        }
    stateListAnimator = StateListAnimator().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            scaleAnimator(PRESSED_SCALE, PRESS_FEEDBACK_DURATION_MS, pressInterpolator),
        )
        addState(IntArray(0), scaleAnimator(1f, RELEASE_FEEDBACK_DURATION_MS, releaseInterpolator))
    }
}

private const val PRESSED_SCALE = 0.94f
private const val PRESS_FEEDBACK_DURATION_MS = 95L
private const val RELEASE_FEEDBACK_DURATION_MS = 260L
