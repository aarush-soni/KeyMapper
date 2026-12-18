package com.pebbletap.keymapper

import android.content.Context
import android.view.MotionEvent
import android.view.View

/**
 * A 1x1 invisible window that holds input focus so Android grants us "pointer capture".
 * With capture on, the mouse stops moving a cursor and reports raw relative movement.
 */
class LookView(ctx: Context, private val listener: Listener) : View(ctx) {

    interface Listener {
        fun onDelta(dx: Float, dy: Float)
        fun onButtons(old: Int, now: Int)
        fun onScroll(v: Float)
    }

    private var lastButtons = 0

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setOnCapturedPointerListener { _, ev: MotionEvent ->
            val b = ev.buttonState
            if (b != lastButtons) {
                listener.onButtons(lastButtons, b)
                lastButtons = b
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> listener.onDelta(ev.x, ev.y)
                MotionEvent.ACTION_SCROLL -> listener.onScroll(ev.getAxisValue(MotionEvent.AXIS_VSCROLL))
            }
            true
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            requestFocus()
            requestPointerCapture()
        }
    }

    override fun onDetachedFromWindow() {
        try {
            releasePointerCapture()
        } catch (_: Exception) {
        }
        super.onDetachedFromWindow()
    }
}
