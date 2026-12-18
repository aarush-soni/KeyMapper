package com.pebbletap.keymapper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.min

/**
 * Full-screen editor drawn over the game.
 *  - top bar: + Add, Copy (from another game), Help, Save, Cancel
 *  - tap a control to select it; a settings panel appears (on the opposite side of the screen)
 *  - drag a control onto the game's matching on-screen button
 *  - tap a key box (yellow = waiting), then press a key on the keyboard
 */
class EditorView(private val svc: MapperService, private val profile: Profile) : View(svc) {

    private enum class Menu { NONE, ADD, COPY }
    private class Hit(val rect: RectF, val action: () -> Unit)
    private class Slider(
        val hit: RectF, val trackLeft: Float, val trackW: Float,
        val lo: Float, val hi: Float, val set: (Float) -> Unit
    )

    private class Entry(val type: ItemType, val title: String, val sub: String)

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
    private val left = Paint(label).apply { textAlign = Paint.Align.LEFT }
    private val leftBold = Paint(left).apply { typeface = Typeface.DEFAULT_BOLD }
    private val leftDim = Paint(left).apply {
        textSize = 11 * d
        color = 0xFFB0BEC5.toInt()
    }

    private val barH = 44 * d
    private val loc = IntArray(2)
    private val hits = ArrayList<Hit>()
    private val sliders = ArrayList<Slider>()
    private val blocks = ArrayList<RectF>()
    private val names = HashMap<String, String>()

    private var selected: Item? = null
    private var dragging: Item? = null
    private var activeSlider: Slider? = null
    private var listening = -1
    private var menu = Menu.NONE
    private var showHelp = profile.items.isEmpty()

    private val entries = listOf(
        Entry(ItemType.TAP, "Button", "A key taps a spot"),
        Entry(ItemType.JOY, "Joystick", "4 keys move you"),
        Entry(ItemType.LOOK, "Mouse look", "Mouse turns camera"),
        Entry(ItemType.MLEFT, "Left click", "Fire / tap"),
        Entry(ItemType.MRIGHT, "Right click", "Aim / tap"),
        Entry(ItemType.SCROLLUP, "Scroll up", "Wheel up taps a spot"),
        Entry(ItemType.SCROLLDOWN, "Scroll down", "Wheel down taps a spot")
    )

    private fun appName(pkg: String): String = names.getOrPut(pkg) {
        try {
            val pm = svc.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    private fun keyName(code: Int): String = when (code) {
        0 -> "?"
        KeyEvent.KEYCODE_GRAVE -> "`"
        KeyEvent.KEYCODE_SPACE -> "Space"
        KeyEvent.KEYCODE_SHIFT_LEFT -> "L-Shift"
        KeyEvent.KEYCODE_SHIFT_RIGHT -> "R-Shift"
        KeyEvent.KEYCODE_CTRL_LEFT -> "L-Ctrl"
        KeyEvent.KEYCODE_CTRL_RIGHT -> "R-Ctrl"
        KeyEvent.KEYCODE_ALT_LEFT -> "L-Alt"
        KeyEvent.KEYCODE_ALT_RIGHT -> "R-Alt"
        KeyEvent.KEYCODE_ENTER -> "Enter"
        KeyEvent.KEYCODE_TAB -> "Tab"
        KeyEvent.KEYCODE_DPAD_UP -> "Up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    }

    private fun radiusPx(item: Item, m: Float): Float = when (item.type) {
        ItemType.JOY, ItemType.LOOK -> item.r * m
        ItemType.TAP -> 30 * d
        else -> 34 * d
    }

    private fun toast(s: String) = Toast.makeText(svc, s, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- actions

    private fun select(item: Item) {
        selected = item
        listening = if (item.type == ItemType.TAP && item.key == 0) 0 else -1
    }

    private fun addItem(type: ItemType) {
        menu = Menu.NONE
        if (type != ItemType.TAP && type != ItemType.JOY) {
            val existing = profile.items.firstOrNull { it.type == type }
            if (existing != null) {
                select(existing)
                return
            }
        }
        val item = when (type) {
            ItemType.TAP -> Item(type, 0.5f, 0.5f)
            ItemType.JOY -> Item(type, 0.18f, 0.62f).also {
                it.r = 0.14f
                it.keys = intArrayOf(
                    KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S,
                    KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D
                )
            }
            ItemType.LOOK -> Item(type, 0.68f, 0.5f).also {
                it.r = 0.22f
                it.key = KeyEvent.KEYCODE_GRAVE
            }
            ItemType.MLEFT -> Item(type, 0.86f, 0.62f)
            ItemType.MRIGHT -> Item(type, 0.92f, 0.4f)
            ItemType.SCROLLUP -> Item(type, 0.92f, 0.25f)
            ItemType.SCROLLDOWN -> Item(type, 0.92f, 0.5f)
        }
        profile.items.add(item)
        select(item)
    }

    private fun deleteSelected() {
        selected?.let { profile.items.remove(it) }
        selected = null
        listening = -1
    }

    private fun copyFrom(pkg: String) {
        val other = ProfileStore.load(pkg) ?: return
        profile.items.clear()
        profile.items.addAll(other.items)
        selected = null
        listening = -1
        menu = Menu.NONE
        toast("Copied ${other.items.size} controls from ${appName(pkg)}")
    }

    /** Called by the service when a key is pressed while the editor is open. */
    fun onKey(code: Int) {
        val item = selected
        if (item == null || listening < 0) {
            toast("Select a control and tap its key box first")
            return
        }
        // a key can only do one thing: take it away from any other control
        var stolen = false
        for (o in profile.items) {
            if ((o.type == ItemType.TAP || o.type == ItemType.LOOK) && o.key == code) {
                o.key = 0
                if (o !== item) stolen = true
            }
            if (o.type == ItemType.JOY) {
                for (i in 0..3) {
                    if (o.keys[i] == code) {
                        o.keys[i] = 0
                        if (o !== item) stolen = true
                    }
                }
            }
        }
        when (item.type) {
            ItemType.TAP, ItemType.LOOK -> item.key = code
            ItemType.JOY -> item.keys[listening.coerceIn(0, 3)] = code
            else -> {}
        }
        listening = -1
        if (stolen) toast("${keyName(code)} was used by another control - moved here")
        invalidate()
    }

    // ---------------------------------------------------------------- drawing helpers

    private fun drawFit(c: Canvas, text: String, x: Float, y: Float, maxW: Float, p: Paint) {
        val old = p.textSize
        while (p.measureText(text) > maxW && p.textSize > 7 * d) p.textSize -= 0.5f * d
        c.drawText(text, x, y, p)
        p.textSize = old
    }

    private fun button(
        c: Canvas, text: String, r: RectF, bg: Int, fg: Int, action: () -> Unit
    ) {
        fill.color = bg
        c.drawRoundRect(r, 8 * d, 8 * d, fill)
        label.color = fg
        drawFit(c, text, r.centerX(), r.centerY() + 5 * d, r.width() - 8 * d, label)
        label.color = Color.WHITE
        hits.add(Hit(RectF(r), action))
    }

    private fun chip(c: Canvas, text: String, r: RectF, on: Boolean, action: () -> Unit) {
        button(
            c, text, r,
            if (on) 0xFFFFC107.toInt() else 0xFF37474F.toInt(),
            if (on) Color.BLACK else Color.WHITE,
            action
        )
    }

    private fun slider(
        c: Canvas, name: String, valueText: String, frac: Float, r: RectF,
        lo: Float, hi: Float, set: (Float) -> Unit
    ) {
        val labelW = 120 * d
        drawFit(c, "$name $valueText", r.left, r.centerY() + 5 * d, labelW - 6 * d, left)
        val tl = r.left + labelW
        val tw = r.right - 12 * d - tl
        val cy = r.centerY()
        fill.color = 0xFF546E7A.toInt()
        c.drawRoundRect(RectF(tl, cy - 3 * d, tl + tw, cy + 3 * d), 3 * d, 3 * d, fill)
        fill.color = 0xFFFFC107.toInt()
        c.drawCircle(tl + frac.coerceIn(0f, 1f) * tw, cy, 10 * d, fill)
        sliders.add(Slider(RectF(tl - 12 * d, r.top, tl + tw + 12 * d, r.bottom), tl, tw, lo, hi, set))
    }

    private fun applySlider(s: Slider, x: Float) {
        val f = ((x - s.trackLeft) / s.trackW).coerceIn(0f, 1f)
        s.set(s.lo + f * (s.hi - s.lo))
    }

    private fun card(c: Canvas, r: RectF, color: Int) {
        fill.color = color
        c.drawRoundRect(r, 12 * d, 12 * d, fill)
        blocks.add(RectF(r))
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(c: Canvas) {
        hits.clear()
        sliders.clear()
        blocks.clear()
        val (w, h) = svc.screenSize()
        getLocationOnScreen(loc)
        val vw = width.toFloat()
        val vh = height.toFloat()
        val m = min(w, h).toFloat()
        c.drawColor(0x66000000)

        drawItems(c, w, h, m)
        drawTopBar(c, vw)
        val sel = selected
        if (sel != null) drawPanel(c, sel, vw, vh, h) else drawIdleHint(c, vw, vh)
        when (menu) {
            Menu.ADD -> drawAddMenu(c, vw)
            Menu.COPY -> drawCopyMenu(c, vw)
            Menu.NONE -> {}
        }
        if (showHelp) drawHelp(c, vw, vh)
    }

    private fun drawItems(c: Canvas, w: Int, h: Int, m: Float) {
        for (item in profile.items) {
            val cx = item.x * w - loc[0]
            val cy = item.y * h - loc[1]
            val rad = radiusPx(item, m)
            val sel = item === selected
            line.color = if (sel) Color.YELLOW else Color.WHITE
            line.strokeWidth = (if (sel) 3.5f else 2f) * d
            line.pathEffect = null

            when (item.type) {
                ItemType.JOY -> {
                    fill.color = 0x553F8CFF
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    val o = rad * 0.62f
                    val fw = rad * 0.6f
                    drawFit(c, keyName(item.keys[0]), cx, cy - o, fw, label)
                    drawFit(c, keyName(item.keys[1]), cx, cy + o + 10 * d, fw, label)
                    drawFit(c, keyName(item.keys[2]), cx - o, cy + 5 * d, fw, label)
                    drawFit(c, keyName(item.keys[3]), cx + o, cy + 5 * d, fw, label)
                    c.drawText("MOVE", cx, cy + 4 * d, small)
                }
                ItemType.LOOK -> {
                    fill.color = 0x2250E060
                    c.drawCircle(cx, cy, rad, fill)
                    line.pathEffect = DashPathEffect(floatArrayOf(14 * d, 8 * d), 0f)
                    c.drawCircle(cx, cy, rad, line)
                    c.drawText("MOUSE LOOK", cx, cy - 4 * d, label)
                    drawFit(c, "on/off key: ${keyName(item.key)}", cx, cy + 14 * d, rad * 1.6f, small)
                }
                ItemType.TAP -> {
                    fill.color = 0xAAE53935.toInt()
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    drawFit(c, keyName(item.key), cx, cy + 3 * d, rad * 1.5f, label)
                    c.drawText(if (item.toggle) "toggle" else "hold", cx, cy + 17 * d, small)
                }
                else -> {
                    fill.color = 0xAAFFA000.toInt()
                    c.drawCircle(cx, cy, rad, fill)
                    c.drawCircle(cx, cy, rad, line)
                    val t = when (item.type) {
                        ItemType.MLEFT -> "L-CLICK"
                        ItemType.MRIGHT -> "R-CLICK"
                        ItemType.SCROLLUP -> "SCROLL UP"
                        else -> "SCROLL DN"
                    }
                    drawFit(c, t, cx, cy + 4 * d, rad * 1.7f, small)
                }
            }
        }
    }

    private fun drawTopBar(c: Canvas, vw: Float) {
        val bar = RectF(0f, 0f, vw, barH)
        fill.color = 0xDD111111.toInt()
        c.drawRect(bar, fill)
        blocks.add(bar)
        val pad = 8 * d
        val gap = 4 * d
        val bw = min(78 * d, (vw - 2 * pad - 4 * gap) / 5f)
        val top = 6 * d
        val bottom = barH - 6 * d
        var x = vw - pad
        fun place(): RectF {
            val r = RectF(x - bw, top, x, bottom)
            x -= bw + gap
            return r
        }
        button(c, "Cancel", place(), 0xFF555555.toInt(), Color.WHITE) { svc.closeEditor() }
        button(c, "Save", place(), 0xFF2E7D32.toInt(), Color.WHITE) { svc.saveProfile(profile) }
        button(c, "Help", place(), 0xFF37474F.toInt(), Color.WHITE) { showHelp = true }
        button(c, "Copy", place(), if (menu == Menu.COPY) 0xFFFFC107.toInt() else 0xFF37474F.toInt(),
            if (menu == Menu.COPY) Color.BLACK else Color.WHITE) {
            menu = if (menu == Menu.COPY) Menu.NONE else Menu.COPY
        }
        button(c, "+ Add", place(), 0xFF1565C0.toInt(), Color.WHITE) {
            menu = if (menu == Menu.ADD) Menu.NONE else Menu.ADD
        }
        val room = x - pad
        if (room > 70 * d) {
            drawFit(c, "Editing: " + appName(profile.pkg), pad, barH / 2 + 5 * d, room, leftBold)
        }
    }

    private fun drawIdleHint(c: Canvas, vw: Float, vh: Float) {
        val t = if (profile.items.isEmpty()) "Tap  + Add  to start"
        else "Tap a control to edit it. Drag it to move it."
        val tw = min(vw - 16 * d, label.measureText(t) + 28 * d)
        val r = RectF((vw - tw) / 2f, vh - 46 * d, (vw + tw) / 2f, vh - 12 * d)
        fill.color = 0xCC000000.toInt()
        c.drawRoundRect(r, 17 * d, 17 * d, fill)
        drawFit(c, t, r.centerX(), r.centerY() + 5 * d, r.width() - 16 * d, label)
    }

    private fun titleOf(item: Item): String = when (item.type) {
        ItemType.TAP -> "Button - drag it onto a game button"
        ItemType.JOY -> "Joystick - drag it onto the game's joystick"
        ItemType.LOOK -> "Mouse look - drag to where camera swipes start"
        ItemType.MLEFT -> "Left click - drag it onto the fire button"
        ItemType.MRIGHT -> "Right click - drag it onto the aim button"
        ItemType.SCROLLUP -> "Scroll up - drag it onto the button to tap"
        ItemType.SCROLLDOWN -> "Scroll down - drag it onto the button to tap"
    }

    private fun drawPanel(c: Canvas, item: Item, vw: Float, vh: Float, screenH: Int) {
        val pad = 8 * d
        val rowH = 36 * d
        val rows = when (item.type) {
            ItemType.JOY -> 3
            ItemType.LOOK -> 4
            else -> 2
        }
        val ph = pad + rows * (rowH + pad)
        val pw = min(vw - 2 * pad, 560 * d)
        val px = (vw - pw) / 2f
        val itemY = item.y * screenH - loc[1]
        val py = if (itemY > vh * 0.5f) barH + pad / 2 else vh - ph - pad / 2
        card(c, RectF(px, py, px + pw, py + ph), 0xEE1B1F23.toInt())

        val x0 = px + pad
        val x1 = px + pw - pad
        val avail = x1 - x0
        var y = py + pad

        val del = RectF(x1 - 76 * d, y, x1, y + rowH)
        button(c, "Delete", del, 0xFFB3261E.toInt(), Color.WHITE) { deleteSelected() }
        drawFit(c, titleOf(item), x0, y + rowH / 2 + 5 * d, del.left - x0 - pad, leftBold)
        y += rowH + pad

        when (item.type) {
            ItemType.TAP -> {
                val keyW = avail * 0.5f
                val segW = (avail - keyW - 2 * pad) / 2f
                chip(c, if (listening == 0) "Press a key..." else "Key: ${keyName(item.key)}",
                    RectF(x0, y, x0 + keyW, y + rowH), listening == 0) { listening = 0 }
                chip(c, "Hold", RectF(x0 + keyW + pad, y, x0 + keyW + pad + segW, y + rowH), !item.toggle) {
                    item.toggle = false
                }
                chip(c, "Toggle", RectF(x1 - segW, y, x1, y + rowH), item.toggle) { item.toggle = true }
            }
            ItemType.JOY -> {
                val names4 = listOf("Up", "Down", "Left", "Right")
                val cw = (avail - 3 * pad) / 4f
                for (i in 0..3) {
                    val r = RectF(x0 + i * (cw + pad), y, x0 + i * (cw + pad) + cw, y + rowH)
                    chip(c, if (listening == i) "Press..." else "${names4[i]}: ${keyName(item.keys[i])}",
                        r, listening == i) { listening = i }
                }
                y += rowH + pad
                slider(c, "Size", "${(item.r * 100).toInt()}%", (item.r - 0.05f) / 0.45f,
                    RectF(x0, y, x1, y + rowH), 0.05f, 0.5f) { item.r = it }
            }
            ItemType.LOOK -> {
                val cw = (avail - 2 * pad) / 3f
                chip(c, if (listening == 0) "Press a key..." else "On/off key: ${keyName(item.key)}",
                    RectF(x0, y, x0 + cw, y + rowH), listening == 0) { listening = 0 }
                chip(c, "Invert Y: " + (if (item.invertY) "on" else "off"),
                    RectF(x0 + cw + pad, y, x0 + 2 * cw + pad, y + rowH), item.invertY) {
                    item.invertY = !item.invertY
                }
                chip(c, "Auto-start: " + (if (item.autoStart) "on" else "off"),
                    RectF(x1 - cw, y, x1, y + rowH), item.autoStart) { item.autoStart = !item.autoStart }
                y += rowH + pad
                slider(c, "Area", "${(item.r * 100).toInt()}%", (item.r - 0.05f) / 0.45f,
                    RectF(x0, y, x1, y + rowH), 0.05f, 0.5f) { item.r = it }
                y += rowH + pad
                slider(c, "Sensitivity", String.format("%.1f", item.sens), (item.sens - 0.2f) / 5.8f,
                    RectF(x0, y, x1, y + rowH), 0.2f, 6f) {
                    item.sens = Math.round(it * 10) / 10f
                }
            }
            else -> {
                drawFit(c, "Works while mouse look is on. Turn it on with its on/off key.",
                    x0, y + rowH / 2 + 4 * d, avail, leftDim)
            }
        }
    }

    private fun drawAddMenu(c: Canvas, vw: Float) {
        val pad = 8 * d
        val cellH = 46 * d
        val cw = min(210 * d, (vw - 3 * pad) / 2f)
        val rows = (entries.size + 1) / 2
        val mw = cw * 2 + 3 * pad
        val mh = rows * (cellH + pad) + pad
        val rect = RectF(pad, barH + pad / 2, pad + mw, barH + pad / 2 + mh)
        card(c, rect, 0xF01B1F23.toInt())
        entries.forEachIndexed { i, e ->
            val r = RectF(
                rect.left + pad + (i % 2) * (cw + pad),
                rect.top + pad + (i / 2) * (cellH + pad),
                rect.left + pad + (i % 2) * (cw + pad) + cw,
                rect.top + pad + (i / 2) * (cellH + pad) + cellH
            )
            val exists = e.type != ItemType.TAP && e.type != ItemType.JOY &&
                profile.items.any { it.type == e.type }
            fill.color = 0xFF2A3036.toInt()
            c.drawRoundRect(r, 8 * d, 8 * d, fill)
            drawFit(c, e.title, r.left + 10 * d, r.top + 19 * d, cw - 20 * d, leftBold)
            drawFit(c, if (exists) "already added - tap to select" else e.sub,
                r.left + 10 * d, r.top + 36 * d, cw - 20 * d, leftDim)
            hits.add(Hit(r) { addItem(e.type) })
        }
    }

    private fun drawCopyMenu(c: Canvas, vw: Float) {
        val pad = 8 * d
        val rowH = 40 * d
        val others = ProfileStore.list().filter { it != profile.pkg }.take(6)
        val mw = min(320 * d, vw - 2 * pad)
        val count = if (others.isEmpty()) 1 else others.size
        val mh = pad + count * (rowH + pad) + (if (others.isEmpty()) 0f else 22 * d)
        val rect = RectF(pad, barH + pad / 2, pad + mw, barH + pad / 2 + mh)
        card(c, rect, 0xF01B1F23.toInt())
        var y = rect.top + pad
        if (others.isEmpty()) {
            drawFit(c, "No other saved games yet", rect.left + pad, y + rowH / 2 + 4 * d, mw - 2 * pad, leftDim)
            return
        }
        drawFit(c, "Copy controls from (replaces this game's):", rect.left + pad, y + 10 * d, mw - 2 * pad, leftDim)
        y += 22 * d
        for (pkg in others) {
            val r = RectF(rect.left + pad, y, rect.right - pad, y + rowH)
            fill.color = 0xFF2A3036.toInt()
            c.drawRoundRect(r, 8 * d, 8 * d, fill)
            drawFit(c, appName(pkg), r.left + 10 * d, r.centerY() + 5 * d, r.width() - 20 * d, left)
            hits.add(Hit(r) { copyFrom(pkg) })
            y += rowH + pad
        }
    }

    private fun drawHelp(c: Canvas, vw: Float, vh: Float) {
        val lines = listOf(
            "1.  Tap  + Add  and pick a control.",
            "2.  Drag its circle onto the same button in the game.",
            "3.  Tap its key box (it turns yellow), then press a key.",
            "4.  Tap  Save.  This game's map loads by itself next time.",
            "",
            "Button: Hold = pressed while key is down. Toggle = press once to hold, again to release.",
            "Mouse look: turn it on with its key, then the mouse moves the camera.",
            "Clicks and scroll wheel only work while mouse look is on.",
            "F11 closes the editor. F12 turns the mapper on/off."
        )
        val pad = 14 * d
        val lh = 22 * d
        val cw = min(vw - 24 * d, 520 * d)
        val ch = pad * 2 + 30 * d + lines.size * lh + 20 * d
        val r = RectF((vw - cw) / 2f, (vh - ch) / 2f, (vw + cw) / 2f, (vh + ch) / 2f)
        fill.color = 0x99000000.toInt()
        c.drawRect(0f, 0f, vw, vh, fill)
        fill.color = 0xFF1B1F23.toInt()
        c.drawRoundRect(r, 14 * d, 14 * d, fill)
        var y = r.top + pad + 18 * d
        drawFit(c, "How to set up a game", r.left + pad, y, cw - 2 * pad, leftBold)
        y += 12 * d
        for (t in lines) {
            y += lh
            if (t.isNotEmpty()) drawFit(c, t, r.left + pad, y, cw - 2 * pad, left)
        }
        y += lh + 4 * d
        drawFit(c, "Tap anywhere to close", r.left + pad, y, cw - 2 * pad, leftDim)
    }

    // ---------------------------------------------------------------- touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val (w, h) = svc.screenSize()
        getLocationOnScreen(loc)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (showHelp) {
                    showHelp = false
                    invalidate()
                    return true
                }
                for (i in hits.indices.reversed()) {
                    val hit = hits[i]
                    if (hit.rect.contains(e.x, e.y)) {
                        hit.action()
                        invalidate()
                        return true
                    }
                }
                for (s in sliders) {
                    if (s.hit.contains(e.x, e.y)) {
                        activeSlider = s
                        applySlider(s, e.x)
                        invalidate()
                        return true
                    }
                }
                for (b in blocks) {
                    if (b.contains(e.x, e.y)) return true
                }
                if (menu != Menu.NONE) {
                    menu = Menu.NONE
                    invalidate()
                    return true
                }
                val m = min(w, h).toFloat()
                val found = profile.items
                    .filter {
                        hypot(it.x * w - loc[0] - e.x, it.y * h - loc[1] - e.y) <= radiusPx(it, m)
                    }
                    .minByOrNull { radiusPx(it, m) }
                if (found != null) {
                    select(found)
                } else {
                    selected = null
                    listening = -1
                }
                dragging = found
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val s = activeSlider
                if (s != null) {
                    applySlider(s, e.x)
                    invalidate()
                } else {
                    dragging?.let {
                        it.x = ((e.x + loc[0]) / w).coerceIn(0.02f, 0.98f)
                        it.y = ((e.y + loc[1]) / h).coerceIn(0.02f, 0.98f)
                        invalidate()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = null
                activeSlider = null
            }
        }
        return true
    }
}
