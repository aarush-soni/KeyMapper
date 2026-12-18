package com.pebbletap.keymapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager

/** Small draggable floating button. Tap = open/close editor, long-press = mapper on/off. */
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
            !svc.mapperOn -> 0xAA888888.toInt()
            svc.lookOn -> 0xAAFF9800.toInt()
            svc.profile != null -> 0xAA2E7D32.toInt()
            else -> 0xAA37474F.toInt()
        }
        paint.style = Paint.Style.FILL
        paint.color = color
        val r = width / 2f
        c.drawCircle(r, r, r - 2 * d, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 18 * d
        c.drawText("K", r, r + 6 * d, paint)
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
                if (!moved && !longPressed) svc.toggleEditor()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }
}
