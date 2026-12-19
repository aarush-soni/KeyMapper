package com.pebbletap.keymapper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager

/**
 * Small draggable floating "K" button.
 *  tap        = open / close the editor
 *  long-press = mapper on / off
 *  drag       = move it (it snaps to the nearest screen edge and remembers its place)
 *
 * Colour tells the state:  grey = mapper off,  orange = mouse look on,
 * green = this game has a key map,  blue-grey = no key map for this game yet.
 */
class BubbleView(
    private val svc: MapperService,
    private val lp: WindowManager.LayoutParams
) : View(svc) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(svc).scaledTouchSlop
    private var startRawX = 0f
    private var startRawY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false
    private var longPressed = false
    private val longPress = Runnable {
        longPressed = true
        svc.toggleMapper()
    }

    override fun onDraw(c: Canvas) {
        val color = when {
            !svc.mapperOn -> 0xFF888888.toInt()
            svc.lookOn -> 0xFFFF9800.toInt()
            svc.profile != null -> 0xFF2E7D32.toInt()
            else -> 0xFF37474F.toInt()
        }
        val alpha = Prefs.bubbleAlpha * 255 / 100
        val r = width / 2f
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = alpha
        c.drawCircle(r, r, r - 2 * d, paint)
        paint.color = Color.WHITE
        paint.alpha = maxOf(alpha, 180)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = width * 0.41f
        c.drawText("K", r, r + width * 0.14f, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = e.rawX
                startRawY = e.rawY
                startX = lp.x
                startY = lp.y
                moved = false
                longPressed = false
                postDelayed(longPress, 600)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - startRawX
                val dy = e.rawY - startRawY
                if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                }
                if (moved) {
                    lp.x = startX + dx.toInt()
                    lp.y = startY + dy.toInt()
                    try {
                        svc.wm.updateViewLayout(this, lp)
                    } catch (_: Exception) {
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (moved) snapToEdge()
                else if (!longPressed) svc.toggleEditor()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }

    private fun snapToEdge() {
        val (w, h) = svc.screenSize()
        val size = lp.width
        lp.x = if (lp.x + size / 2 < w / 2) 0 else w - size
        lp.y = lp.y.coerceIn(0, maxOf(0, h - size))
        try {
            svc.wm.updateViewLayout(this, lp)
        } catch (_: Exception) {
        }
        Prefs.bubbleX = lp.x
        Prefs.bubbleY = lp.y
    }
}
