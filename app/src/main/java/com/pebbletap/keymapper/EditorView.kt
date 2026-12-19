package com.pebbletap.keymapper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.min

/**
 * Full-screen editor drawn over the game.
 *  1. Add a control (+ Tap, + Joystick, ...).
 *  2. Drag it onto the game's on-screen button.
 *  3. Tap it, then press the key you want for it.
 *  4. Press Save.
 */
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
    private var dragSnapped = false
    private var downX = 0f
    private var downY = 0f
    private var joyStep = 0
    private val loc = IntArray(2)
    private var barBottom = 0f
    private var collapsed = false
    private var note: String? = null

    private val undoStack = ArrayList<String>()

    private inner class Btn(var text: String, val color: Int, val action: () -> Unit) {
        val rect = RectF()
    }

    private val cAdd = 0xCC222222.toInt()
    private val cEdit = 0xCC333355.toInt()

    private val toolsBtn: Btn = Btn("Hide tools", 0xCC444444.toInt()) {
        collapsed = !collapsed
        toolsBtn.text = if (collapsed) "Show tools" else "Hide tools"
    }
    private val saveBtn = Btn("Save", 0xCC2E7D32.toInt()) { svc.saveProfile(profile) }
    private val cancelBtn = Btn("Cancel", 0xCC555555.toInt()) { svc.closeEditor() }

    private val allButtons: List<Btn> = listOf(
        toolsBtn,
        Btn("+ Tap", cAdd) { add(ItemType.TAP) },
        Btn("+ Joystick", cAdd) { add(ItemType.JOY) },
        Btn("+ Look", cAdd) { add(ItemType.LOOK) },
        Btn("+ L-Click", cAdd) { add(ItemType.MLEFT) },
        Btn("+ R-Click", cAdd) { add(ItemType.MRIGHT) },
        Btn("Size +", cEdit) { size(0.01f) },
        Btn("Size -", cEdit) { size(-0.01f) },
        Btn("Sens +", cEdit) { sens(0.1f) },
        Btn("Sens -", cEdit) { sens(-0.1f) },
        Btn("Hold/Toggle", cEdit) { switchMode() },
        Btn("Copy", cEdit) { duplicate() },
        Btn("Undo", cEdit) { undo() },
        Btn("Delete", 0xCC7A2A2A.toInt()) { delete() },
        Btn("Clear all", 0xCC7A2A2A.toInt()) { clearAll() },
        saveBtn,
        cancelBtn
    )

    private val collapsedButtons = listOf(toolsBtn, saveBtn, cancelBtn)

    private fun visibleButtons() = if (collapsed) collapsedButtons else allButtons

    private fun radiusPx(item: Item, m: Float): Float = when (item.type) {
        ItemType.JOY, ItemType.LOOK -> item.r * m
        ItemType.TAP -> 30 * d
        else -> 34 * d
    }

    // ---------------------------------------------------------------- undo

    private fun snap() {
        undoStack.add(profile.toJson().toString())
        if (undoStack.size > 30) undoStack.removeAt(0)
    }

    private fun undo() {
        if (undoStack.isEmpty()) {
            note = "Nothing to undo"
            return
        }
        val old = Profile.fromJson(JSONObject(undoStack.removeAt(undoStack.size - 1)))
        profile.items.clear()
        profile.items.addAll(old.items)
        selected = null
        joyStep = 0
        note = "Undone"
    }

    // ---------------------------------------------------------------- actions

    private fun add(type: ItemType) {
        if (type == ItemType.LOOK || type == ItemType.MLEFT || type == ItemType.MRIGHT) {
            val existing = profile.items.firstOrNull { it.type == type }
            if (existing != null) {
                selected = existing
                joyStep = 0
                note = "Only one of these per game - selected the existing one"
                return
            }
        }
        snap()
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
    }

    private fun size(delta: Float) {
        val it = selected
        if (it == null || (it.type != ItemType.JOY && it.type != ItemType.LOOK)) {
            note = "Select a Joystick or Look area first"
            return
        }
        snap()
        it.r = (it.r + delta).coerceIn(0.05f, 0.5f)
    }

    private fun sens(delta: Float) {
        val it = selected
        if (it == null || it.type != ItemType.LOOK) {
            note = "Select the Look area first"
            return
        }
        snap()
        it.sens = Math.round((it.sens + delta).coerceIn(0.2f, 6f) * 10) / 10f
    }

    private fun switchMode() {
        val it = selected
        if (it == null || it.type != ItemType.TAP) {
            note = "Select a Tap button first"
            return
        }
        snap()
        it.mode = if (it.mode == TapMode.HOLD) TapMode.TOGGLE else TapMode.HOLD
        note = if (it.mode == TapMode.TOGGLE) "Toggle: press once to hold, press again to release"
        else "Hold: finger stays down while you hold the key"
    }

    private fun duplicate() {
        val it = selected
        if (it == null || (it.type != ItemType.TAP && it.type != ItemType.JOY)) {
            note = "Select a Tap or Joystick first"
            return
        }
        snap()
        val c = it.copy()
        c.x = (it.x + 0.05f).coerceIn(0.02f, 0.98f)
        c.y = (it.y + 0.05f).coerceIn(0.02f, 0.98f)
        c.key = 0
        c.keys = intArrayOf(0, 0, 0, 0)
        profile.items.add(c)
        selected = c
        joyStep = 0
        note = "Copied - now press a key for the copy"
    }

    private fun delete() {
        val it = selected
        if (it == null) {
            note = "Select a control first"
            return
        }
        snap()
        profile.items.remove(it)
        selected = null
    }

    private fun clearAll() {
        if (profile.items.isEmpty()) return
        snap()
        profile.items.clear()
        selected = null
        note = "Cleared - press Undo to bring it back"
    }

    /** Called by the service when a key is pressed while the editor is open. */
    fun onKey(code: Int) {
        val item = selected
        if (item == null) {
            note = "Tap a control first, then press its key"
            invalidate()
            return
        }
        when (item.type) {
            ItemType.TAP, ItemType.LOOK -> {
                snap()
                item.key = code
            }
            ItemType.JOY -> {
                snap()
                item.keys[joyStep % 4] = code
                joyStep++
            }
            else -> note = "Mouse buttons need no key"
        }
        invalidate()
    }

    // ---------------------------------------------------------------- drawing

    private fun layoutButtons(viewW: Float) {
        val bw = 84 * d
        val bh = 34 * d
        val g = 5 * d
        var x = g
        var y = g
        for (b in visibleButtons()) {
            if (x + bw > viewW - g) {
                x = g
                y += bh + g
            }
            b.rect.set(x, y, x + bw, y + bh)
            x += bw + g
        }
        barBottom = y + bh + g
    }

    private fun pill(c: Canvas, text: String, cx: Float, cy: Float, p: Paint, bg: Int) {
        val w = p.measureText(text) + 20 * d
        val h = 24 * d
        fill.color = bg
        c.drawRoundRect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, 12 * d, 12 * d, fill)
        c.drawText(text, cx, cy + 4 * d, p)
    }

    override fun onDraw(c: Canvas) {
        val (w, h) = svc.screenSize()
        getLocationOnScreen(loc)
        val m = min(w, h).toFloat()
        val conflicts = profile.conflicts()
        c.drawColor(0x88000000.toInt())

        for (item in profile.items) {
            val cx = item.x * w - loc[0]
            val cy = item.y * h - loc[1]
            val rad = radiusPx(item, m)
            val isSel = item === selected
            val clash = item.usedKeys().any { it in conflicts }
            line.color = if (isSel) Color.YELLOW else if (clash) 0xFFFF7043.toInt() else Color.WHITE
            line.strokeWidth = (if (isSel) 3 else 2) * d
            line.pathEffect = null

            when (item.type) {
                ItemType.JOY -> {
                    fill.color = 0x553F8CFF
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    val o = rad * 0.62f
                    c.drawText(Keys.name(item.keys[0]), cx, cy - o, label)
                    c.drawText(Keys.name(item.keys[1]), cx, cy + o + 10 * d, label)
                    c.drawText(Keys.name(item.keys[2]), cx - o, cy + 5 * d, label)
                    c.drawText(Keys.name(item.keys[3]), cx + o, cy + 5 * d, label)
                    c.drawText("MOVE", cx, cy + 4 * d, small)
                }
                ItemType.LOOK -> {
                    fill.color = 0x2250E060
                    c.drawCircle(cx, cy, rad, fill)
                    line.pathEffect = DashPathEffect(floatArrayOf(14 * d, 8 * d), 0f)
                    c.drawCircle(cx, cy, rad, line)
                    c.drawText("MOUSE LOOK", cx, cy - 4 * d, label)
                    c.drawText("toggle: ${Keys.name(item.key)}   sens ${item.sens}", cx, cy + 14 * d, small)
                }
                ItemType.TAP -> {
                    fill.color = 0xAAE53935.toInt()
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    val toggle = item.mode == TapMode.TOGGLE
                    c.drawText(Keys.name(item.key), cx, cy + (if (toggle) 0 else 5) * d, label)
                    if (toggle) c.drawText("toggle", cx, cy + 14 * d, small)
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
        for (b in visibleButtons()) {
            fill.color = b.color
            c.drawRoundRect(b.rect, 8 * d, 8 * d, fill)
            c.drawText(b.text, b.rect.centerX(), b.rect.centerY() + 5 * d, small)
        }

        val hint = when (selected?.type) {
            ItemType.JOY -> "Press key for " + listOf("UP", "DOWN", "LEFT", "RIGHT")[joyStep % 4]
            ItemType.TAP -> "Press the key for this button"
            ItemType.LOOK -> "Press the key that turns mouse look on/off"
            ItemType.MLEFT, ItemType.MRIGHT -> "Drag onto your fire / aim button (works while mouse look is on)"
            null -> if (profile.items.isEmpty()) "Start with + Tap or + Joystick, then drag it onto the game's button"
            else "Tap a control, then press its key.  Drag to move it."
        }
        var y = barBottom + 20 * d
        pill(c, hint, width / 2f, y, label, 0xAA000000.toInt())
        y += 28 * d
        if (conflicts.isNotEmpty()) {
            val names = conflicts.joinToString(", ") { Keys.name(it) }
            pill(c, "Key used twice: $names", width / 2f, y, small, 0xCCBF360C.toInt())
            y += 28 * d
        }
        note?.let {
            pill(c, it, width / 2f, y, small, 0xCC37474F.toInt())
        }
        c.drawText(profile.pkg, width / 2f, height - 10 * d, small)
    }

    // ---------------------------------------------------------------- touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val (w, h) = svc.screenSize()
        getLocationOnScreen(loc)
        val m = min(w, h).toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                note = null
                for (b in visibleButtons()) {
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
                dragSnapped = false
                downX = e.x
                downY = e.y
                joyStep = 0
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                dragging?.let {
                    if (!dragSnapped) {
                        // wait for a real drag so a simple tap doesn't fill the undo list
                        if (hypot(e.x - downX, e.y - downY) < 6 * d) return true
                        snap()
                        dragSnapped = true
                    }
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
