package com.pebbletap.keymapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper

/**
 * Turns "finger down / move / up" calls into continuous multi-touch gestures.
 *
 * Android only lets an accessibility service inject gestures, so every active finger is
 * re-sent as a short stroke (SEG ms) that continues the previous one. All fingers go
 * into the same gesture, which is what makes joystick + buttons + mouse-look work at once.
 */
class TouchEngine(private val service: MapperService) {

    private class Ptr(var x: Float, var y: Float) {
        var lastX = x
        var lastY = y
        var stroke: StrokeDescription? = null
    }

    private val active = LinkedHashMap<String, Ptr>()
    private val closing = ArrayList<Ptr>()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private val seg = 40L

    fun isActive(id: String) = active.containsKey(id)

    fun down(id: String, x: Float, y: Float) {
        if (active.containsKey(id)) return
        active[id] = Ptr(x, y)
        pump()
    }

    fun move(id: String, x: Float, y: Float) {
        val p = active[id] ?: return
        p.x = x
        p.y = y
        pump()
    }

    fun up(id: String) {
        val p = active.remove(id) ?: return
        closing.add(p)
        pump()
    }

    fun releaseAll() {
        closing.addAll(active.values)
        active.clear()
        pump()
    }

    private fun stroke(p: Ptr, cont: Boolean, w: Int, h: Int): StrokeDescription {
        val maxX = w - 2f
        val maxY = h - 2f
        val sx = p.lastX.coerceIn(1f, maxX)
        val sy = p.lastY.coerceIn(1f, maxY)
        val tx = p.x.coerceIn(1f, maxX - 1f)
        val ty = p.y.coerceIn(1f, maxY - 1f)
        // A held finger needs a path with some length; alternate by half a pixel so it never drifts.
        val ex = if (Math.abs(tx - sx) < 0.6f && Math.abs(ty - sy) < 0.6f) {
            if (sx <= tx + 0.1f) tx + 0.5f else tx
        } else tx
        val path = Path()
        path.moveTo(sx, sy)
        path.lineTo(ex, ty)
        p.lastX = ex
        p.lastY = ty
        val prev = p.stroke
        val s = if (prev == null) StrokeDescription(path, 0, seg, cont)
        else prev.continueStroke(path, 0, seg, cont)
        p.stroke = s
        return s
    }

    private fun pump() {
        if (running) return
        if (active.isEmpty() && closing.isEmpty()) return
        val (w, h) = service.screenSize()
        val b = GestureDescription.Builder()
        var n = 0
        for (p in closing) {
            if (n >= 9) break
            b.addStroke(stroke(p, false, w, h))
            n++
        }
        closing.clear()
        for (p in active.values) {
            if (n >= 9) break
            b.addStroke(stroke(p, true, w, h))
            n++
        }
        if (n == 0) return
        running = true
        val ok = service.dispatchGesture(b.build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                running = false
                handler.post { pump() }
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                running = false
                for (p in active.values) p.stroke = null
                handler.post { pump() }
            }
        }, handler)
        if (!ok) {
            running = false
            active.clear()
            closing.clear()
        }
    }
}
