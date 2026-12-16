package com.saurabh.messages

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator

/** Lightweight, dependency-free motion helpers shared by the Messages UI. */
internal object MessagesMotion {
    private const val LIST_DURATION_MS = 260L
    private const val LIST_STAGGER_MS = 32L
    private const val MAX_STAGGERED_ITEMS = 8

    fun animateMessageBubble(view: View, outgoing: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.translationX = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }

        // Outgoing rows are inserted locally and can be refreshed again by the sent-status
        // broadcast. Keep their entrance subtle so they never appear to blink or restart.
        val distance = if (outgoing) 0f else view.resources.displayMetrics.density * 18f
        view.animate().cancel()
        view.alpha = if (outgoing) 0.55f else 0f
        view.translationX = if (outgoing) 0f else -distance
        view.scaleX = if (outgoing) 0.995f else 0.98f
        view.scaleY = if (outgoing) 0.995f else 0.98f
        view.animate()
            .alpha(1f)
            .translationX(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(if (outgoing) 150L else 240L)
            .setInterpolator(DecelerateInterpolator(1.7f))
            .withEndAction {
                view.alpha = 1f
                view.translationX = 0f
                view.scaleX = 1f
                view.scaleY = 1f
            }
            .start()
    }

    /** Small press feedback that does not consume the view's click/long-click events. */
    fun animatePress(view: View, pressed: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }

        view.animate().cancel()
        view.animate()
            .scaleX(if (pressed) 0.92f else 1f)
            .scaleY(if (pressed) 0.92f else 1f)
            .setDuration(if (pressed) 90L else 150L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
    }

    /** Fade a small auxiliary label without changing its layout footprint abruptly. */
    fun animateCounter(view: View, visible: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.visibility = if (visible) View.VISIBLE else View.GONE
            return
        }

        view.animate().cancel()
        if (visible) {
            if (view.visibility != View.VISIBLE) {
                view.alpha = 0f
                view.visibility = View.VISIBLE
            }
            view.animate()
                .alpha(1f)
                .setDuration(140L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
        } else if (view.visibility == View.VISIBLE) {
            view.animate()
                .alpha(0f)
                .setDuration(100L)
                .withEndAction {
                    view.visibility = View.GONE
                    view.alpha = 1f
                }
                .start()
        }
    }

    /** Subtle composer lift as the keyboard opens or closes. */
    fun animateComposerForIme(view: View, keyboardVisible: Boolean, elevation: Float) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.elevation = elevation
            return
        }
        view.animate().cancel()
        view.animate()
            .translationY(0f)
            .setDuration(160L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()
        view.animate().setListener(null)
        view.animate()
            .setDuration(160L)
            .withEndAction { view.elevation = if (keyboardVisible) elevation + 2f else elevation }
            .start()
    }


    /** Entrance for compact popup surfaces (menus and SIM selector). */
    fun animatePopup(view: View) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.animate().cancel()
        view.alpha = 0f
        view.scaleX = 0.96f
        view.scaleY = 0.96f
        view.pivotX = view.width / 2f
        view.pivotY = 0f
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(170L)
            .setInterpolator(DecelerateInterpolator(1.7f))
            .start()
    }

    /** Short entrance/exit for the contextual selection toolbar. */
    fun animateToolbar(view: View, visible: Boolean, onHidden: (() -> Unit)? = null) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.translationY = 0f
            view.visibility = if (visible) View.VISIBLE else View.GONE
            if (!visible) onHidden?.invoke()
            return
        }
        view.animate().cancel()
        if (visible) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationY = -view.resources.displayMetrics.density * 8f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        } else if (view.visibility == View.VISIBLE) {
            view.animate()
                .alpha(0f)
                .translationY(-view.resources.displayMetrics.density * 6f)
                .setDuration(130L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .withEndAction {
                    view.visibility = View.GONE
                    view.alpha = 1f
                    view.translationY = 0f
                    onHidden?.invoke()
                }
                .start()
        } else {
            onHidden?.invoke()
        }
    }

    /** Adds non-consuming touch feedback to an existing clickable control. */
    fun installPressFeedback(view: View, pressedScale: Float = 0.96f) {
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> animatePressTo(target, true, pressedScale)
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> animatePressTo(target, false, 1f)
            }
            false
        }
    }

    private fun animatePressTo(view: View, pressed: Boolean, scale: Float) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return
        view.animate().cancel()
        view.animate()
            .scaleX(if (pressed) scale else 1f)
            .scaleY(if (pressed) scale else 1f)
            .setDuration(if (pressed) 75L else 135L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    /** Staggered, lightweight entrance for selected attachment thumbnails. */
    fun animateAttachment(view: View, index: Int) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        view.alpha = 0f
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.animate().cancel()
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay((index.coerceAtMost(5) * 28L))
            .setDuration(170L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    fun animateConversationRow(view: View, position: Int) {
        // Android's animator duration scale is respected by ViewPropertyAnimator.
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            view.translationY = 0f
            return
        }

        val distance = view.resources.displayMetrics.density * 10f
        view.alpha = 0f
        view.translationY = distance
        view.animate().cancel()
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay((position.coerceAtMost(MAX_STAGGERED_ITEMS - 1) * LIST_STAGGER_MS))
            .setDuration(LIST_DURATION_MS)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction {
                view.alpha = 1f
                view.translationY = 0f
            }
            .start()
    }
}
