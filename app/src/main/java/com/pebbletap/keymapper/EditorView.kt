package com.pebbletap.keymapper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** Full-screen editor drawn over the game. Drag items onto the on-screen controls, tap one, press its key. */
class EditorView(private val svc: MapperService, private val profile: Profile) : View(svc) {

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * d
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 13 * d
    }
    private val small = Paint(label).apply { textSize = 11 * d }

    private var selected: Item? = null
    private var dragging: Item? = null
    private var joyStep = 0
    private val loc = IntArray(2)
    private var barBottom = 0f

    private inner class Btn(val text: String, val color: Int, val action: () -> Unit) {
        val rect = RectF()
    }

    private val buttons = listOf(
        Btn("+ Tap", 0xCC222222.toInt()) { add(ItemType.TAP) },
        Btn("+ Joystick", 0xCC222222.toInt()) { add(ItemType.JOY) },
        Btn("+ Look", 0xCC222222.toInt()) { add(ItemType.LOOK) },
        Btn("+ L-Click", 0xCC222222.toInt()) { add(ItemType.MLEFT) },
        Btn("+ R-Click", 0xCC222222.toInt()) { add(ItemType.MRIGHT) },
        Btn("Size +", 0xCC333344.toInt()) { size(0.01f) },
        Btn("Size -", 0xCC333344.toInt()) { size(-0.01f) },
        Btn("Sens +", 0xCC333344.toInt()) { sens(0.1f) },
        Btn("Sens -", 0xCC333344.toInt()) { sens(-0.1f) },
        Btn("Delete", 0xCC7A2A2A.toInt()) { delete() },
        Btn("Save", 0xCC2E7D32.toInt()) { svc.saveProfile(profile) },
        Btn("Cancel", 0xCC555555.toInt()) { svc.closeEditor() }
    )

    private fun keyName(code: Int): String =
        if (code == 0) "?" else KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

    private fun radiusPx(item: Item, m: Float): Float = when (item.type) {
        ItemType.JOY, ItemType.LOOK -> item.r * m
        ItemType.TAP -> 30 * d
        else -> 34 * d
    }

    // ---------------------------------------------------------------- actions

    private fun add(type: ItemType) {
        if (type == ItemType.LOOK || type == ItemType.MLEFT || type == ItemType.MRIGHT) {
            val existing = profile.items.firstOrNull { it.type == type }
            if (existing != null) {
                selected = existing
                joyStep = 0
                invalidate()
                return
            }
        }
        val item = when (type) {
            ItemType.TAP -> Item(type, 0.5f, 0.5f)
            ItemType.JOY -> Item(type, 0.18f, 0.68f).also {
                it.r = 0.14f
                it.keys = intArrayOf(
                    KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S,
                    KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D
                )
            }
            ItemType.LOOK -> Item(type, 0.65f, 0.5f).also {
                it.r = 0.22f
                it.key = KeyEvent.KEYCODE_GRAVE
            }
            ItemType.MLEFT -> Item(type, 0.85f, 0.65f)
            ItemType.MRIGHT -> Item(type, 0.92f, 0.42f)
        }
        profile.items.add(item)
        selected = item
        joyStep = 0
        invalidate()
    }

    private fun size(delta: Float) {
        selected?.let {
            if (it.type == ItemType.JOY || it.type == ItemType.LOOK) {
                it.r = (it.r + delta).coerceIn(0.05f, 0.5f)
            }
        }
        invalidate()
    }

    private fun sens(delta: Float) {
        selected?.let {
            if (it.type == ItemType.LOOK) {
                it.sens = Math.round((it.sens + delta).coerceIn(0.2f, 6f) * 10) / 10f
            }
        }
        invalidate()
    }

    private fun delete() {
        selected?.let { profile.items.remove(it) }
        selected = null
        invalidate()
    }

    /** Called by the service when a key is pressed while the editor is open. */
    fun onKey(code: Int) {
        val item = selected ?: return
        when (item.type) {
            ItemType.TAP, ItemType.LOOK -> item.key = code
            ItemType.JOY -> {
                item.keys[joyStep % 4] = code
                joyStep++
            }
            else -> {}
        }
        invalidate()
    }

    // ---------------------------------------------------------------- drawing

    private fun layoutButtons(viewW: Float) {
        val bw = 92 * d
        val bh = 36 * d
        val g = 6 * d
        var x = g
        var y = g
        for (b in buttons) {
            if (x + bw > viewW - g) {
                x = g
                y += bh + g
            }
            b.rect.set(x, y, x + bw, y + bh)
            x += bw + g
        }
        barBottom = y + bh + g
    }

    override fun onDraw(c: Canvas) {
        val (w, h) = svc.screenSize()
        getLocationOnScreen(loc)
        val m = min(w, h).toFloat()
        c.drawColor(0x88000000.toInt())

        for (item in profile.items) {
            val cx = item.x * w - loc[0]
            val cy = item.y * h - loc[1]
            val rad = radiusPx(item, m)
            val isSel = item === selected
            line.color = if (isSel) Color.YELLOW else Color.WHITE
            line.strokeWidth = (if (isSel) 3 else 2) * d
            line.pathEffect = null

            when (item.type) {
                ItemType.JOY -> {
                    fill.color = 0x553F8CFF
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    val o = rad * 0.62f
                    c.drawText(keyName(item.keys[0]), cx, cy - o, label)
                    c.drawText(keyName(item.keys[1]), cx, cy + o + 10 * d, label)
                    c.drawText(keyName(item.keys[2]), cx - o, cy + 5 * d, label)
                    c.drawText(keyName(item.keys[3]), cx + o, cy + 5 * d, label)
                    c.drawText("MOVE", cx, cy + 4 * d, small)
                }
                ItemType.LOOK -> {
                    fill.color = 0x2250E060
                    c.drawCircle(cx, cy, rad, fill)
                    line.pathEffect = DashPathEffect(floatArrayOf(14 * d, 8 * d), 0f)
                    c.drawCircle(cx, cy, rad, line)
                    c.drawText("MOUSE LOOK", cx, cy - 4 * d, label)
                    c.drawText("toggle: ${keyName(item.key)}   sens ${item.sens}", cx, cy + 14 * d, small)
                }
                ItemType.TAP -> {
                    fill.color = 0xAAE53935.toInt()
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    c.drawText(keyName(item.key), cx, cy + 5 * d, label)
                }
                ItemType.MLEFT, ItemType.MRIGHT -> {
                    fill.color = 0xAAFFA000.toInt()
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    c.drawText(if (item.type == ItemType.MLEFT) "L-CLICK" else "R-CLICK", cx, cy + 5 * d, small)
                }
            }
        }

        layoutButtons(width.toFloat())
        for (b in buttons) {
            fill.color = b.color
            c.drawRoundRect(b.rect, 8 * d, 8 * d, fill)
            c.drawText(b.text, b.rect.centerX(), b.rect.centerY() + 5 * d, label)
        }

        val hint = when (selected?.type) {
            ItemType.JOY -> "Press key for " + listOf("UP", "DOWN", "LEFT", "RIGHT")[joyStep % 4]
            ItemType.TAP -> "Press the key for this button"
            ItemType.LOOK -> "Press the key that turns mouse look on/off"
            ItemType.MLEFT, ItemType.MRIGHT -> "Drag onto your fire / aim button (works while mouse look is on)"
            null -> "Add controls, drag them onto the game's buttons, tap one, then press its key"
        }
        c.drawText(hint, width / 2f, barBottom + 18 * d, label)
        c.drawText(profile.pkg, width / 2f, barBottom + 36 * d, small)
    }

    // ---------------------------------------------------------------- touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val (w, h) = svc.screenSize()
        getLocationOnScreen(loc)
        val m = min(w, h).toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                for (b in buttons) {
                    if (b.rect.contains(e.x, e.y)) {
                        b.action()
                        invalidate()
                        return true
                    }
                }
                val hit = profile.items
                    .filter {
                        hypot(it.x * w - loc[0] - e.x, it.y * h - loc[1] - e.y) <= radiusPx(it, m)
                    }
                    .minByOrNull { radiusPx(it, m) }
                selected = hit
                dragging = hit
                joyStep = 0
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                dragging?.let {
                    it.x = ((e.x + loc[0]) / w).coerceIn(0.02f, 0.98f)
                    it.y = ((e.y + loc[1]) / h).coerceIn(0.02f, 0.98f)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = null
        }
        return true
    }
}
